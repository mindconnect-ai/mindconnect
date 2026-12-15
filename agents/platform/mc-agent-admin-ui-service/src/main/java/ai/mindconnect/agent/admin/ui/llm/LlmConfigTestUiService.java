package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.model.UiPatch;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * LLM config screens: the "Test config" dialog that sends a message, text to embed, a recording or
 * text to speak through a config.
 */
@UiEndpoint(name = "LlmConfigTest", value = LlmConfigUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class LlmConfigTestUiService {

    static final String DIALOG_ID = "llm-test-dialog";

    public static final String META_HEADER = "X-Mc-Test-Meta";

    private final LlmConfigService llmConfigService;
    private final LlmConfigTestService testService;

    public LlmConfigTestUiService(LlmConfigService llmConfigService, LlmConfigTestService testService) {
        this.llmConfigService = llmConfigService;
        this.testService = testService;
    }

    @UiGet("/{id}/test")
    public UiPatch testDialog(String id) {
        return testPatch(config(id), null, null);
    }

    @UiPost("/{id}/test")
    public UiPatch runTest(String id, Map<String, Object> raw) {
        LlmConfig config = config(id);
        String message = new FormBody(raw).str("message");
        return testPatch(config, message, testService.test(config, message));
    }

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

    @UiPost("/{id}/test-speech")
    public UiResponse speak(String id, Map<String, Object> raw) {
        LlmConfig config = config(id);
        String text = new FormBody(raw).str("message");
        LlmConfigTestService.SpeechTest test = testService.testSpeech(config, text);
        if (!test.result().ok()) return UiResponse.patch(testPatch(config, text, test.result()));
        byte[] audio = test.audio();
        return UiResponse.file("speech", test.contentType(), audio.length, () -> new ByteArrayInputStream(audio))
                .inline().withHeader(META_HEADER, "OK - " + test.result().durationMs() + " ms - "
                        + test.contentType() + " - " + Math.max(1, audio.length / 1024) + " KB");
    }

    private LlmConfig config(String id) {
        return llmConfigService.findConfig(LlmConfigId.of(id))
                .orElseThrow(() -> DomainException.notFound("LLM config", id));
    }

    private LlmConfigType typeOfConfigBehindAnyAlias(LlmConfig config) {
        if (!config.isAlias()) return config.type();
        try {
            return llmConfigService.findResolvedConfig(config.name())
                    .map(LlmConfig::type)
                    .orElse(config.type());
        } catch (RuntimeException e) {
            return config.type();
        }
    }

    private UiPatch testPatch(LlmConfig c, String message, LlmConfigTestService.Result result) {
        var component = new LlmConfigTestComponent(c, typeOfConfigBehindAnyAlias(c), message, result);
        return DialogPatch.open(DIALOG_ID, component.title(), component.render());
    }
}
