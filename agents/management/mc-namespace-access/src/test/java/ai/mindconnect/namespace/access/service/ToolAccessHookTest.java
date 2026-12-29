package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The model is offered the tools the session's user may use, and a call of another is answered in its
 * place: a group {@code trading} alone uses the {@code bank_*} tools, and the tools of an MCP server answer
 * to the server too. A session without a user is the system's and keeps every tool.
 */
class ToolAccessHookTest {

    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");
    private static final AgentDefinition CLERK = AgentDefinition.of("clerk", "any")
            .withDescription("Clerks.")
            .withInstructions("You clerk.");
    private static final List<ToolDefinition> OFFERED = List.of(tool("bank_transfer"), tool("bank_balance"),
            tool("web_search"), tool("wiki_read"), tool("ask_user"));

    private static ToolDefinition tool(String name) {
        return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
    }

    private static AgentContext sessionOf(UserId user) {
        return new AgentContext(new Session(SessionId.of("s-" + user), user, Optional.empty(), CLERK, Map.of(),
                Instant.EPOCH), CLERK, TurnId.of("t1"));
    }

    /** ada trades; bank_* is trading's alone; the server "Secret wiki" is nobody's but the system's. */
    private static PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ToolRegistry.class, () -> new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolRequest request) {
                return Optional.empty();
            }

            @Override
            public Map<String, Set<String>> toolNamesByGroup() {
                return Map.of("banking", Set.of("bank_transfer", "bank_balance"), "web", Set.of("web_search"),
                        ToolAccessHook.MCP_GROUP, Set.of("wiki_read"));
            }

            @Override
            public Optional<String> subgroup(String toolName) {
                return toolName.equals("wiki_read") ? Optional.of("Secret wiki") : Optional.empty();
            }
        });
        registry.contribute(GroupProvider.class, (user, namespace) -> user.equals(ADA) ? Set.of("trading") : Set.of());
        registry.contribute(AccessRule.class, (who, action, what) -> switch (what) {
            case AccessResource.Tool tool when action == AccessAction.USE && tool.name().startsWith("bank_") ->
                    who.inGroup("trading") ? AccessVote.ALLOW : AccessVote.DENY;
            case AccessResource.McpServer server when server.name().equals("Secret wiki") -> AccessVote.DENY;
            default -> AccessVote.ABSTAIN;
        });
        registry.add(new AccessPlugin());
        registry.start();
        return registry;
    }

    private static List<String> offeredTo(PluginRegistry registry, UserId user) {
        return registry.run(SessionHook.TOOL_OFFER, sessionOf(user), context -> OFFERED).stream()
                .map(ToolDefinition::name).toList();
    }

    private static ToolOutput call(PluginRegistry registry, UserId user, String toolName) {
        return registry.run(ToolHook.CALL, new ToolExecution(ToolCall.of("c1", toolName, Map.of()),
                ToolBinding.of(toolName), new ToolCallScope(Optional.ofNullable(user), Optional.empty(),
                        Optional.empty(), Optional.empty(), SessionDirectories.NONE)), running -> ToolOutput.ok("ran"));
    }

    @Test
    void the_model_is_offered_only_the_tools_the_sessions_user_may_use() {
        PluginRegistry registry = registry();

        assertThat(offeredTo(registry, ADA)).containsExactly("bank_transfer", "bank_balance", "web_search", "ask_user");
        assertThat(offeredTo(registry, BOB)).containsExactly("web_search", "ask_user");
    }

    @Test
    void a_tool_offered_under_another_name_is_asked_about_by_its_own() {
        PluginRegistry registry = registry();
        ToolExecution aliased = new ToolExecution(ToolCall.of("c1", "pay", Map.of()),
                ToolBinding.of("pay").forTool("bank_transfer"), new ToolCallScope(Optional.of(BOB), Optional.empty(),
                        Optional.empty(), Optional.empty(), SessionDirectories.NONE));

        assertThat(registry.run(ToolHook.CALL, aliased, running -> ToolOutput.ok("ran")))
                .isEqualTo(ToolOutput.failed("Error: pay is not permitted for this user"));
    }

    @Test
    void a_call_of_a_tool_the_user_may_not_use_is_answered_in_its_place() {
        PluginRegistry registry = registry();

        assertThat(call(registry, ADA, "bank_transfer")).isEqualTo(ToolOutput.ok("ran"));
        assertThat(call(registry, BOB, "bank_transfer"))
                .isEqualTo(ToolOutput.failed("Error: bank_transfer is not permitted for this user"));
        assertThat(call(registry, BOB, "wiki_read"))
                .isEqualTo(ToolOutput.failed("Error: wiki_read is not permitted for this user"));
    }

    @Test
    void a_session_without_a_user_is_the_systems_and_keeps_every_tool() {
        PluginRegistry registry = registry();

        assertThat(offeredTo(registry, null)).containsExactlyElementsOf(OFFERED.stream().map(ToolDefinition::name).toList());
        assertThat(call(registry, null, "wiki_read")).isEqualTo(ToolOutput.ok("ran"));
    }
}
