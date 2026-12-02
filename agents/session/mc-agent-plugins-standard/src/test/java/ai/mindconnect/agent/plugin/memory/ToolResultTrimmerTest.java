package ai.mindconnect.agent.plugin.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.service.SkillToolResolver;

/** What the skill tool returned stays as it is, under whatever name the agent calls that tool. */
class ToolResultTrimmerTest {

    @Test
    void a_skill_loaded_under_an_alias_is_never_made_a_note() {
        AgentDefinition agent = AgentDefinition.of("helper", "Helps.", "You help.")
                .withToolBindings(ToolBinding.of("read_howto").forTool(SkillToolResolver.TOOL));
        ToolResultTrimmer trimmer = new ToolResultTrimmer(String::length, agent, (message, note) -> { });

        List<TurnMessage> trimmed = trimmer.whenFull(List.of(result("m1", "read_howto", "s".repeat(1_000)),
                result("m2", "file_read", "a".repeat(1_000))), 10, 0);

        assertThat(trimmed.get(0).text()).startsWith("sss");
        assertThat(trimmed.get(1).text()).startsWith("[Tool result removed");
    }

    private static TurnMessage result(String id, String toolName, String text) {
        return new TurnMessage(id, "t", TurnMessage.Type.TOOL_RESULT, List.of(new ContentPart.Text(text)), List.of(),
                Map.of("callId", "c-" + id, "toolName", toolName));
    }
}
