package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.LlmConfigTestComponent;
import ai.mindconnect.agentrest.service.LlmConfigTestService;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * The "Test config" dialog: one message, text to embed or recording sent
 * through a config, and the answer shown under the form to send again.
 */
@RestController
@RequestMapping("/admin/api/llm-configs")
public class LlmConfigTestUiController {

    private final LlmConfigService llmConfigService;
    private final LlmConfigTestService testService;

    public LlmConfigTestUiController(LlmConfigService llmConfigService, LlmConfigTestService testService) {
        this.llmConfigService = llmConfigService;
        this.testService = testService;
    }

    @GetMapping("/{id}/test")
    public ResponseEntity<UiPatch> testDialog(@PathVariable("id") String idValue) {
        LlmConfigId id = LlmConfigId.of(idValue);
        return llmConfigService.findConfig(id)
                .map(c -> ResponseEntity.ok(testPatch(c, null, null)))
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/test")
    public ResponseEntity<UiPatch> runTest(@PathVariable("id") String idValue,
                                           @RequestBody Map<String, Object> raw) {
        LlmConfigId id = LlmConfigId.of(idValue);
        var body = new FormBody(raw);
        String message = body.str("message");
        return llmConfigService.findConfig(id)
                .map(c -> {
                    LlmConfigTestService.Result result = testService.test(c, message);
                    return ResponseEntity.ok(testPatch(c, message, result));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** A separate endpoint because a recording comes as multipart, not a form body. */
    @PostMapping(value = "/{id}/test-audio",
            consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UiPatch> runAudioTest(
            @PathVariable("id") String idValue,
            @RequestParam("audio") org.springframework.web.multipart.MultipartFile audio) {
        LlmConfigId id = LlmConfigId.of(idValue);
        return llmConfigService.findConfig(id)
                .map(c -> {
                    byte[] bytes;
                    try {
                        bytes = audio.getBytes();
                    } catch (java.io.IOException e) {
                        return ResponseEntity.ok(testPatch(c, null,
                                LlmConfigTestService.Result.error(
                                        "Could not read the upload: " + e.getMessage(), 0)));
                    }
                    String filename = audio.getOriginalFilename() == null
                            ? "recording.webm" : audio.getOriginalFilename();
                    LlmConfigTestService.Result result = testService.testTranscription(
                            c, bytes, filename, audio.getContentType());
                    return ResponseEntity.ok(testPatch(c, null, result));
                })
                .orElse(ResponseEntity.notFound().build());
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

    @PostMapping("/test-dialog/close")
    public UiPatch closeTestDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove("llm-test-dialog"));
    }

    /** {@code result} is null for the initial open. */
    private UiPatch testPatch(LlmConfig c, String message, LlmConfigTestService.Result result) {
        var component = new LlmConfigTestComponent(c, effectiveType(c), message, result);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("llm-test-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("llm-test-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
