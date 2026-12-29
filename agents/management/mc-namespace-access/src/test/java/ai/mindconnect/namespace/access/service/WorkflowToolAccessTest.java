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
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A grant on a stored workflow acts on its chat tool {@code workflow_<id>}: hidden from and refused to whoever
 * the grant does not name, offered to whom it names. A grant on the tool itself still counts, and a tool of
 * another group that happens to start with {@code workflow_} is no workflow's.
 */
class WorkflowToolAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");
    private static final AgentDefinition CLERK = AgentDefinition.of("clerk", "any")
            .withDescription("Clerks.").withInstructions("You clerk.");
    private static final List<ToolDefinition> OFFERED = List.of(tool("workflow_payroll"), tool("workflow_invoices"),
            tool("workflow_open"), tool("workflow_payroll_notes"));

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private final PluginRegistry registry = registry();

    private static ToolDefinition tool(String name) {
        return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
    }

    /** payroll is the payroll group's (anna), the tool workflow_invoices bob's; the rest open. */
    private PluginRegistry registry() {
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(ANNA).email(), NamespaceRole.USER);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
        namespaces.changeAccess(ACME, ns -> ns
                .withGroup("payroll", Set.of(namespaces.actor(ANNA).email()))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "payroll", Set.of("group:payroll")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.TOOL, "workflow_invoices",
                        Set.of(AccessGrant.user(namespaces.actor(BOB).email())))));
        PluginRegistry built = new DefaultPluginRegistry();
        built.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(ACME));
        built.provide(NamespaceService.class, () -> namespaces);
        built.provide(ToolRegistry.class, () -> new ToolRegistry() {
            @Override
            public Optional<Tool> resolve(ToolRequest request) {
                return Optional.empty();
            }

            @Override
            public Map<String, Set<String>> toolNamesByGroup() {
                return Map.of(ToolAccessHook.WORKFLOW_GROUP, Set.of("workflow_payroll", "workflow_invoices",
                        "workflow_open"), "notes", Set.of("workflow_payroll_notes"));
            }

            @Override
            public Optional<String> subgroup(String toolName) {
                return Optional.empty();
            }
        });
        built.add(new AccessPlugin());
        built.start();
        return built;
    }

    private static AgentContext sessionOf(UserId user) {
        return new AgentContext(new Session(SessionId.of("s-" + user), user, Optional.empty(), CLERK, Map.of(),
                Instant.EPOCH), CLERK, TurnId.of("t1"));
    }

    private List<String> offeredTo(UserId user) {
        return registry.run(SessionHook.TOOL_OFFER, sessionOf(user), context -> OFFERED).stream()
                .map(ToolDefinition::name).toList();
    }

    private ToolOutput call(UserId user, String toolName) {
        return registry.run(ToolHook.CALL, new ToolExecution(ToolCall.of("c1", toolName, Map.of()),
                ToolBinding.of(toolName), new ToolCallScope(Optional.ofNullable(user), Optional.empty(),
                        Optional.empty(), Optional.empty(), SessionDirectories.NONE)), running -> ToolOutput.ok("ran"));
    }

    @Test
    void a_workflow_grant_hides_its_tool_from_whom_it_does_not_name() {
        assertThat(offeredTo(ANNA)).containsExactly("workflow_payroll", "workflow_open", "workflow_payroll_notes");
        assertThat(offeredTo(BOB)).containsExactly("workflow_invoices", "workflow_open", "workflow_payroll_notes");
        assertThat(offeredTo(CAROL)).as("the manager").containsExactlyElementsOf(
                OFFERED.stream().map(ToolDefinition::name).toList());
    }

    @Test
    void a_call_of_a_workflow_the_user_may_not_use_is_answered_in_its_place() {
        assertThat(call(ANNA, "workflow_payroll")).isEqualTo(ToolOutput.ok("ran"));
        assertThat(call(BOB, "workflow_payroll"))
                .isEqualTo(ToolOutput.failed("Error: workflow_payroll is not permitted for this user"));
        assertThat(call(null, "workflow_payroll")).as("the system").isEqualTo(ToolOutput.ok("ran"));
    }
}
