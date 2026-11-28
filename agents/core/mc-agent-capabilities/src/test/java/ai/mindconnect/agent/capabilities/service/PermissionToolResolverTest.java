package ai.mindconnect.agent.capabilities.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.capabilities.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

class PermissionToolResolverTest {

    private final ToolResolver tools = ToolResolver.of(List.of(tool("list_files"), tool("delete_file"), tool("bash")));

    @Test
    void a_denied_tool_is_neither_offered_nor_resolved_and_an_asked_one_needs_approval() {
        PermissionToolResolver ruled = new PermissionToolResolver(tools,
                PermissionRule.deny("bash"), PermissionRule.ask("delete_file"));

        assertThat(ruled.tools()).extracting(ToolDefinition::name).containsExactly("list_files", "delete_file");
        assertThat(ruled.resolve("bash")).isEmpty();
        assertThat(ruled.needsApproval(new ToolCall("c1", "delete_file", Map.of()))).isTrue();
        assertThat(ruled.needsApproval(new ToolCall("c2", "list_files", Map.of()))).isFalse();
    }

    @Test
    void the_first_rule_that_covers_a_tool_decides() {
        PermissionToolResolver ruled = new PermissionToolResolver(tools,
                PermissionRule.allow("list_files"), PermissionRule.ask(PermissionRule.ANY));

        assertThat(ruled.needsApproval(new ToolCall("c1", "list_files", Map.of()))).isFalse();
        assertThat(ruled.needsApproval(new ToolCall("c2", "bash", Map.of()))).isTrue();
    }

    private static Tool tool(String name) {
        return Tool.of(new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object")), arguments -> name);
    }
}
