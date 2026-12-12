package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.llm.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Admin UI LLM configs: the speech test, a controller because its audio carries the meta line in
 * its own header.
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
