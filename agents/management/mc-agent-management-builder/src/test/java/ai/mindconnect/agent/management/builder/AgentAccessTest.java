package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.Plugin;

/**
 * The runtime asks the access policy wherever a scope reaches an agent: creating, changing, copying and
 * deleting one needs {@code MANAGE}, by the default rules the namespace's managers'; running a session on
 * one needs {@code USE}; an agent a scope may not read does not exist for it.
 */
@Timeout(30)
class AgentAccessTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final AgentDefinition TRADER = AgentDefinition.of("trader", "any")
            .withDescription("Trades.")
            .withInstructions("You trade.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId CAROL = UserId.of("carol");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");

    /** carol creates acme and manages it; anna works in it as a user. */
    private LocalManagementRuntime runtime(Plugin... plugins) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class);
        for (Plugin plugin : plugins) {
            builder.plugin(plugin);
        }
        LocalManagementRuntime runtime = builder.build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        return runtime;
    }

    /** Only carol may run the trader, and nobody else sees it. */
    private static Plugin traderIsCarols() {
        return Plugin.of("trader-is-carols", registry -> registry.contribute(AccessRule.class, (who, action, what) ->
                what instanceof AccessResource.Agent agent && agent.name().equals("trader") && !who.isSystem()
                        ? (who.is(CAROL) ? AccessVote.ALLOW : AccessVote.DENY) : AccessVote.ABSTAIN));
    }

    @Test
    void the_namespaces_manager_creates_changes_copies_and_deletes_an_agent() {
        try (LocalManagementRuntime runtime = runtime()) {
            AgentManagement carols = runtime.in(Scope.of(ACME, CAROL)).agentManagement();

            ManagedAgent created = carols.create(ManagedAgent.of(ASSISTANT));
            ManagedAgent changed = carols.update(created.id(), created.version(), agent -> agent.withDefinition(
                    agent.definition().withDescription("Helps more.")));
            ManagedAgent copy = carols.copy(created.id());
            carols.delete(copy.id());

            assertThat(changed.definition().description()).isEqualTo("Helps more.");
            assertThat(carols.findAgentById(copy.id())).isEmpty();
        }
    }

    @Test
    void a_user_may_not_shape_an_agent_but_reads_and_runs_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedAgent created = runtime.in(Scope.of(ACME, CAROL)).agentManagement().create(ManagedAgent.of(ASSISTANT));
            ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));
            AgentManagement annas = anna.agentManagement();

            assertThatThrownBy(() -> annas.create(ManagedAgent.of(TRADER))).isInstanceOf(AccessDeniedException.class)
                    .hasMessage("anna in acme may not manage Agent[name=trader, owner=null]");
            assertThatThrownBy(() -> annas.update(created.id(), created.version(), agent -> agent))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.copy(created.id())).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.delete(created.id())).isInstanceOf(AccessDeniedException.class);

            assertThat(annas.findAgentByName("assistant")).isPresent();
            assertThat(anna.openSession(StoredAgents.named(anna, "assistant")).ask("Hello?")).isEqualTo("Answered.");
        }
    }

    @Test
    void an_agent_the_user_may_not_use_opens_no_session_and_one_they_may_not_read_does_not_exist_for_them() {
        try (LocalManagementRuntime runtime = runtime(traderIsCarols())) {
            runtime.in(Scope.system(ACME)).agentManagement().create(ManagedAgent.of(TRADER));
            ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));

            assertThatThrownBy(() -> anna.openSession(SessionSpec.of(TRADER))).isInstanceOf(AccessDeniedException.class)
                    .hasMessage("anna in acme may not use Agent[name=trader, owner=null]");
            assertThatThrownBy(() -> anna.sessionManagement().createSession(SessionSpec.of(ANNA, TRADER)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(anna.agentManagement().findAgentByName("trader")).as("not found, not refused").isEmpty();
            assertThat(anna.agentManagement().getAgents()).extracting(agent -> agent.definition().name())
                    .doesNotContain("trader");
            assertThatThrownBy(() -> anna.openSession(StoredAgents.named(anna, "trader"))).isInstanceOf(NotFoundException.class);

            assertThat(runtime.in(Scope.of(ACME, CAROL)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, CAROL)), "trader")).ask("Buy?")).isEqualTo("Answered.");
        }
    }

    @Test
    void a_session_changes_to_an_agent_only_one_its_user_may_use() {
        try (LocalManagementRuntime runtime = runtime(traderIsCarols())) {
            ManagedAgent trader = runtime.in(Scope.system(ACME)).agentManagement().create(ManagedAgent.of(TRADER));
            ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));
            var session = anna.openSession(SessionSpec.of(ASSISTANT)).sessionId();

            assertThatThrownBy(() -> anna.sessionManagement().useAgent(session, trader.id()))
                    .as("a stored agent she may not read is none").isInstanceOf(NotFoundException.class)
                    .hasMessage("Agent not found: " + trader.id().value());
            assertThatThrownBy(() -> anna.sessionManagement().changeAgent(session, TRADER))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void the_system_shapes_and_runs_every_agent() {
        try (LocalManagementRuntime runtime = runtime(traderIsCarols())) {
            ManagementRuntime system = runtime.in(Scope.system(ACME));
            system.agentManagement().create(ManagedAgent.of(TRADER));

            assertThat(system.openSession(SessionSpec.of(ANNA, TRADER)).ask("Buy?")).isEqualTo("Answered.");
        }
    }
}
