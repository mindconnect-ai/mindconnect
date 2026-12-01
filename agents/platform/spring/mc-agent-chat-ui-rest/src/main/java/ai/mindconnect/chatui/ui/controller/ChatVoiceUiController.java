package ai.mindconnect.chatui.ui.controller;

import ai.mindconnect.chatui.ui.component.ChatFormComponent;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import ai.mindconnect.agent.SessionId;

/**
 * Speaking into the chat instead of typing. The answer is the composer's
 * textarea with the transcript in it: nothing is submitted on the speaker's
 * behalf, they send or correct it.
 *
 * <p>The model is the LLM config named {@value #CONFIG_NAME}, a name an alias
 * can point at whichever speech-to-text config should serve the chat.
 */
@RestController
@RequestMapping("/chat/api/sessions/{sessionId}/voice")
public class ChatVoiceUiController {

    /** The transcription API's default, defined once so a rename cannot leave the two apart. */
    public static final String CONFIG_NAME =
            ai.mindconnect.agentrest.service.TranscriptionJobService.DEFAULT_CONFIG_NAME;

    private static final Logger log = LoggerFactory.getLogger(ChatVoiceUiController.class);

    private final ObjectProvider<LlmTranscriptionGateway> transcription;
    private final ai.mindconnect.chatui.service.SessionOwnership ownership;
    private final ai.mindconnect.chatui.service.ActiveStreams activeStreams;

    public ChatVoiceUiController(ObjectProvider<LlmTranscriptionGateway> transcription,
                                 ai.mindconnect.chatui.service.SessionOwnership ownership,
                                 ai.mindconnect.chatui.service.ActiveStreams activeStreams) {
        this.transcription = transcription;
        this.ownership = ownership;
        this.activeStreams = activeStreams;
    }

    /** Anything already typed arrives as {@code message} and stays in front: dictating adds, never replaces. */
    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UiPatch> transcribe(@PathVariable("sessionId") String sessionIdValue,
                                              @RequestParam("audio") MultipartFile audio,
                                              @RequestParam(value = "message", required = false) String typed,
                                              @AuthenticationPrincipal OidcUser user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (!ownsSession(sessionId, user)) {
            return ResponseEntity.notFound().build();
        }
        LlmTranscriptionGateway speech = transcription.getIfAvailable();
        if (speech == null) {
            return ResponseEntity.ok(toast(UiToast.error(
                    "This server has no speech-to-text gateway.").title("Dictation unavailable")));
        }
        if (audio.isEmpty()) {
            return ResponseEntity.ok(toast(UiToast.error(
                    "The recording was empty.").title("Nothing to transcribe")));
        }

        String filename = audio.getOriginalFilename() == null ? "recording.webm" : audio.getOriginalFilename();
        LlmTranscriptionResult result;
        try {
            result = speech.transcribe(CONFIG_NAME, LlmTranscriptionGatewayRequest.of(
                    audio.getBytes(), filename, audio.getContentType()));
        } catch (Exception e) {
            log.warn("Dictation in session {} failed: {}", sessionId, e.toString());
            return ResponseEntity.ok(toast(UiToast.error(reason(e)).title("Dictation failed")));
        }

        String spoken = result.text() == null ? "" : result.text().strip();
        if (spoken.isEmpty()) {
            return ResponseEntity.ok(toast(UiToast.error(
                    "The model heard nothing in the recording.").title("Nothing recognised")));
        }
        log.info("Dictated {} characters into session {}", spoken.length(), sessionId);
        if (isStreaming(sessionId)) {
            return ResponseEntity.ok(toast(UiToast.info(spoken)
                    .title("Heard while the agent was answering")
                    // Sticky: the words are gone once the toast is.
                    .sticky()));
        }
        return ResponseEntity.ok(UiPatch.of().patch(UiPatch.Operation.replace(
                "message", ChatFormComponent.messageField(join(typed, spoken)))));
    }

    private boolean ownsSession(SessionId sessionId, OidcUser user) {
        return ownership.owned(sessionId, user).isPresent();
    }

    private boolean isStreaming(SessionId sessionId) {
        return activeStreams.findHandle(ai.mindconnect.chatui.service.SessionOwnership.channelOf(sessionId)).isPresent();
    }

    private static String join(String typed, String spoken) {
        if (typed == null || typed.isBlank()) return spoken;
        String head = typed.stripTrailing();
        return head.isEmpty() ? spoken : head + " " + spoken;
    }

    /** A missing config is the likely failure and deserves a sentence that says what to do. */
    private static String reason(Exception e) {
        // Decided by the exception type, not the message: a config of the
        // wrong type mentions the name too.
        if (e instanceof ai.mindconnect.common.DomainException) {
            return "No LLM config named '" + CONFIG_NAME + "'. Create one of type "
                    + "Speech to text in the admin UI, or point an alias of that name at one.";
        }
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static UiPatch toast(UiToast toast) {
        return UiPatch.of().toast(toast);
    }
}
