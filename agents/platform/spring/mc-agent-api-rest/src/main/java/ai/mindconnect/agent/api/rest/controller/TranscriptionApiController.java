package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.swagger.v3.oas.annotations.Operation;

import ai.mindconnect.agent.api.service.transcription.TranscriptionApiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionEvent;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionSubmission;
import ai.mindconnect.agent.api.service.transcription.TranscriptionJob;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.channel.Subscription;

/**
 * Turning a recording into text, as a job.
 *
 * <p>A job and not a straight answer: a long recording outlasts a comfortable
 * request, and the queue behind this retries and survives a restart.
 */
@RestController
@RequestMapping("/api/transcriptions")
public class TranscriptionApiController {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionApiController.class);

    /** How long an events connection stays open before the client reattaches. */
    private static final long STREAM_TIMEOUT_MS = 300_000L;

    private final TranscriptionApiService transcriptionApiService;
    private final ObjectMapper objectMapper;

    public TranscriptionApiController(ManagementRuntime runtime,
                                     @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper objectMapper) {
        this.transcriptionApiService = new TranscriptionApiService(runtime);
        this.objectMapper = SessionSse.frames(objectMapper);
    }

    @Operation(tags = "Transcriptions", summary = "Queue a recording for transcription",
            description = "Multipart upload of an audio file (WebM, WAV, MP3, M4A, OGG, FLAC). "
                    + "Answers 202 with the job id plus the URL to poll and the URL to stream. "
                    + "'model' names an LLM config of type SPEECH_TO_TEXT — an alias of that name "
                    + "is followed; omitted, the config named 'speech-to-text' serves.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TranscriptionJob> submit(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "model", required = false) String model,
            @RequestParam(value = "language", required = false) String language,
            @RequestParam(value = "prompt", required = false) String prompt) throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("The recording is empty");
        }
        TranscriptionJob job = transcriptionApiService.submit(
                TranscriptionSubmission.of(file.getBytes(), file.getOriginalFilename())
                        .withContentType(file.getContentType())
                        .withConfigName(model)
                        .withLanguage(language)
                        .withPrompt(prompt));
        log.info("POST /api/transcriptions file=\"{}\" ({} bytes) → job {}, recording {}",
                file.getOriginalFilename(), file.getSize(), job.id(), job.fileId());
        return ResponseEntity.accepted().body(job);
    }

    @Operation(tags = "Transcriptions", summary = "Fetch a transcription job",
            description = "The job's status, and its transcript once it is done. 'wait' holds the "
                    + "request for up to that many seconds (max 60) until the job ends — a caller "
                    + "who wants the synchronous feel without polling.")
    @GetMapping("/{taskId}")
    public ResponseEntity<TranscriptionJob> result(
            @PathVariable String taskId,
            @RequestParam(value = "wait", required = false) Integer wait) {
        return ResponseEntity.ok(transcriptionApiService.result(taskId,
                Duration.ofSeconds(wait == null ? 0 : Math.max(wait, 0))).orElseThrow(() -> notFound(taskId)));
    }

    @Operation(tags = "Transcriptions", summary = "Stream a transcription job's events (SSE)",
            description = "Server-Sent Events from the job's channel: queued, running, and the "
                    + "transcript on completion. The stream starts with the job's state as it is "
                    + "now, so a client that attaches late is not left waiting, and closes when "
                    + "the job ends. 'lastSequence' resumes a dropped connection without a gap.")
    @GetMapping(value = "/{taskId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(
            @PathVariable String taskId,
            @RequestParam(value = "lastSequence", required = false) Long lastSequence) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        Optional<Subscription> watching = transcriptionApiService.events(taskId, lastSequence == null ? 0 : lastSequence,
                (event, sequence) -> {
                    send(emitter, event, sequence);
                    if (event.ended()) emitter.complete();
                });
        if (watching.isEmpty()) {
            throw notFound(taskId);
        }
        emitter.onCompletion(() -> close(watching.get()));
        emitter.onTimeout(() -> close(watching.get()));
        emitter.onError(e -> close(watching.get()));
        return ResponseEntity.ok(emitter);
    }

    /** The event as the wire reads it, with its {@code sequence} first: the cursor a dropped connection resumes from. */
    private void send(SseEmitter emitter, TranscriptionEvent event, long sequence) {
        try {
            TranscriptionEvent seen = new TranscriptionEvent(TranscriptionJob.wireStatus(event.status()), event.text(),
                    event.language(), event.error());
            emitter.send(SseEmitter.event()
                    .name(seen.status())
                    .data(objectMapper.writeValueAsString(objectMapper.createObjectNode().put("sequence", sequence)
                            .setAll((ObjectNode) objectMapper.valueToTree(seen))), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            // The client went away, or the connection broke. Nothing to
            // salvage here: the job carries on and its result stays fetchable.
            emitter.completeWithError(e);
        }
    }

    private static NoSuchElementException notFound(String taskId) {
        return new NoSuchElementException("There is no transcription job " + taskId);
    }

    private static void close(Subscription subscription) {
        try {
            subscription.close();
        } catch (Exception ignored) {
            // closing twice is normal — completion and timeout can both fire
        }
    }
}
