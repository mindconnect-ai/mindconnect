package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.component.LlmConfigTestComponent;
import ai.mindconnect.agent.api.service.LlmConfigTestService;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPatch;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * The "Test config" dialog: one message, text to embed, recording or text to
 * speak sent through a config, and the answer shown under the form to send again.
 * The spoken answer comes back as audio with a header of its own, which the
 * endpoint framework does not write: {@link #speak} serves the controller that does.
 */
@UiEndpoint(name = "LlmConfigTest", value = LlmConfigUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class LlmConfigTestUiService {

    static final String DIALOG_ID = "llm-test-dialog";

    private final LlmConfigService llmConfigService;
    private final LlmConfigTestService testService;

    public LlmConfigTestUiService(LlmConfigService llmConfigService, LlmConfigTestService testService) {
        this.llmConfigService = llmConfigService;
        this.testService = testService;
    }

    /** @throws DomainException NOT_FOUND for no such config */
    @UiGet("/{id}/test")
    public UiPatch testDialog(String id) {
        return testPatch(config(id), null, null);
    }

    /** @throws DomainException NOT_FOUND for no such config */
    @UiPost("/{id}/test")
    public UiPatch runTest(String id, Map<String, Object> raw) {
        LlmConfig config = config(id);
        String message = new FormBody(raw).str("message");
        return testPatch(config, message, testService.test(config, message));
    }

    /**
     * A separate endpoint because a recording comes as an upload, not a form body.
     *
     * @throws DomainException NOT_FOUND for no such config
     */
    @UiPost("/{id}/test-audio")
    public UiPatch runAudioTest(String id, @UiUploaded(value = "audio", required = true) UiUploadedFile audio) {
        LlmConfig config = config(id);
        byte[] bytes;
        try (InputStream in = audio.content().open()) {
            bytes = in.readAllBytes();
        } catch (IOException e) {
            return testPatch(config, null,
                    LlmConfigTestService.Result.error("Could not read the upload: " + e.getMessage(), 0));
        }
        String filename = audio.name() == null ? "recording.webm" : audio.name();
        return testPatch(config, null, testService.testTranscription(config, bytes, filename, audio.contentType()));
    }

    /**
     * The text spoken through the config: on success the audio itself — the dialog's script plays it and
     * writes the meta line — so nothing has to be kept on the server between two requests; a failure as the
     * dialog with the error, like every other test.
     *
     * @throws DomainException NOT_FOUND for no such config
     */
    public SpeechAnswer speak(String id, Map<String, Object> raw) {
        LlmConfig config = config(id);
        String text = new FormBody(raw).str("message");
        LlmConfigTestService.SpeechTest test = testService.testSpeech(config, text);
        if (!test.result().ok()) return new SpeechAnswer(testPatch(config, text, test.result()), null, null, null);
        // A header carries ASCII only, so no middle dots here.
        return new SpeechAnswer(null, test.audio(), test.contentType(), "OK - " + test.result().durationMs() + " ms - "
                + test.contentType() + " - " + Math.max(1, test.audio().length / 1024) + " KB");
    }

    /**
     * What a speech test answers: the dialog with the error, or the audio with its meta line.
     *
     * @param dialog null when the audio is the answer
     */
    public record SpeechAnswer(UiPatch dialog, byte[] audio, String contentType, String meta) {
    }

    @UiPost("/test-dialog/close")
    public UiPatch closeTestDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private LlmConfig config(String id) {
        return llmConfigService.findConfig(LlmConfigId.of(id))
                .orElseThrow(() -> DomainException.notFound("LLM config", id));
    }

    /** An alias carries no type of its own, so the config behind it decides what the dialog asks for. */
    private LlmConfigType effectiveType(LlmConfig config) {
        if (!config.isAlias()) return config.type();
        try {
            return llmConfigService.findResolvedConfig(config.name())
                    .map(LlmConfig::type)
                    .orElse(config.type());
        } catch (RuntimeException e) {
            // A broken, circular or too deep chain is reported in the dialog, not as a 500.
            return config.type();
        }
    }

    /** {@code result} is null for the initial open. */
    private UiPatch testPatch(LlmConfig c, String message, LlmConfigTestService.Result result) {
        var component = new LlmConfigTestComponent(c, effectiveType(c), message, result);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
