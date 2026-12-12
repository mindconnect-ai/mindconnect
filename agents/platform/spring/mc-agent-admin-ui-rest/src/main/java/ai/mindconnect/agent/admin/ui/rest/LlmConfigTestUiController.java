package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.service.LlmConfigUiService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * The speech test of an LLM config: its audio goes out with the meta line in a header of its own, which the
 * endpoint framework does not write, so this one stays a controller. The rest of the test dialog is
 * {@link LlmConfigTestUiService}.
 */
@RestController
@RequestMapping(LlmConfigUiService.API)
public class LlmConfigTestUiController {

    private final LlmConfigTestUiService test;

    public LlmConfigTestUiController(LlmConfigTestUiService test) {
        this.test = test;
    }

    @PostMapping("/{id}/test-speech")
    public ResponseEntity<?> runSpeechTest(@PathVariable("id") String id, @RequestBody Map<String, Object> raw) {
        LlmConfigTestUiService.SpeechAnswer answer = test.speak(id, raw);
        if (answer.dialog() != null) return ResponseEntity.ok(answer.dialog());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(answer.contentType()))
                .header("X-Mc-Test-Meta", answer.meta()).body(answer.audio());
    }
}
