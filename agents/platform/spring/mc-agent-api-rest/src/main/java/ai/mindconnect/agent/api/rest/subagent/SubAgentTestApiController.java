package ai.mindconnect.agent.api.rest.subagent;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.subagent.SubAgentTestApiService;
import ai.mindconnect.agent.api.service.subagent.SubAgentTestView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for trying an agent as a sub-agent of a chat: what {@link SubAgentTestApiService} does, as JSON. */
@Tag(name = "Sessions")
@RestController
public class SubAgentTestApiController {

    /** What a test takes: the one message the agent is to answer. */
    public record TestBody(String message) {
    }

    private final SubAgentTestApiService subAgentTestApiService;

    public SubAgentTestApiController(ManagementRuntime runtime) {
        this.subAgentTestApiService = new SubAgentTestApiService(runtime);
    }

    @Operation(summary = "Try an agent as a sub-agent of a session",
            description = "Body {message}. Runs the message through the agent in a child session that is deleted "
                    + "afterwards, and waits for it, up to three minutes: {outcome, text, asked, durationMillis} "
                    + "with `outcome` answered, asked or failed. `text` is the answer or why it failed; `asked` "
                    + "lists what the agent stopped to ask, each {kind, toolName, arguments, question}, since a "
                    + "test cannot be answered. Refused with 400 (invalid) without a message and 404 (not_found) "
                    + "for a session the caller may not write to or an agent there is none of.")
    @PostMapping("/api/sessions/{id}/sub-agents/{agentName}/test")
    public SubAgentTestView test(@PathVariable String id, @PathVariable String agentName,
                                 @RequestBody TestBody body) {
        return subAgentTestApiService.test(SessionId.of(id), agentName, body.message());
    }
}
