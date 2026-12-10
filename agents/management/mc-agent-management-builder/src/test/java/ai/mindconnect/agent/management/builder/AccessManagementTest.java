package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.out.AccessDecisionListener;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.plugin.Plugin;

/**
 * A namespace's groups and grants, kept through {@code accessManagement()}: its managers' to change, told
 * to the listeners, and what the grants say holds for the agents a user sees and runs.
 */
@Timeout(30)
class AccessManagementTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path data;

    private final List<AccessChange> changes = new ArrayList<>();

    private ManagementRuntime runtime() {
        ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("Answered.")).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("audit", registry -> registry.contribute(AccessDecisionListener.class,
                        new AccessDecisionListener() {
                            @Override
                            public void decided(AccessDecision decision) {
                            }

                            @Override
                            public void changed(AccessChange change) {
                                changes.add(change);
                            }
                        })))
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        for (UserId user : List.of(ANNA, BOB)) {
            runtime.namespaceService().invite(ACME, CAROL, runtime.namespaceService().actor(user).email(),
                    NamespaceRole.USER);
        }
        return runtime;
    }

    @Test
    void a_manager_keeps_the_groups_and_grants_and_every_change_is_told() {
        try (ManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            var anna = runtime.namespaceService().actor(ANNA).email();

            carols.setGroupMembers("support", Set.of(anna));
            carols.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"), AccessAction.USE);

            assertThat(carols.getGroups()).containsEntry("support", Set.of(anna));
            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).singleElement()
                    .satisfies(grant -> assertThat(grant.grantees()).containsExactly("group:support"));
            carols.clearGrants(AccessResource.Agent.of("helpdesk"));
            carols.deleteGroup("support");

            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).isEmpty();
            assertThat(carols.getGroups()).isEmpty();
            assertThat(changes).hasSize(4).allSatisfy(change -> assertThat(change.who().is(CAROL)).isTrue());
        }
    }

    @Test
    void anybody_who_does_not_manage_the_namespace_is_refused() {
        try (ManagementRuntime runtime = runtime()) {
            AccessManagement annas = runtime.in(Scope.of(ACME, ANNA)).accessManagement();

            assertThatThrownBy(annas::getGroups).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.setGroupMembers("mine", Set.of()))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.setGrants(AccessResource.Skill.of("x"), Set.of("group:mine"),
                    AccessAction.USE)).isInstanceOf(AccessDeniedException.class);
            assertThat(changes).isEmpty();
        }
    }

    @Test
    void a_restricted_agent_is_listed_and_run_only_for_those_it_is_granted_to() {
        try (ManagementRuntime runtime = runtime()) {
            var carol = runtime.in(Scope.of(ACME, CAROL));
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("helpdesk", "any")
                    .withDescription("Helps.").withInstructions("You help.")));
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("writer", "any")
                    .withDescription("Writes.").withInstructions("You write.")));
            carol.accessManagement().setGroupMembers("support", Set.of(runtime.namespaceService().actor(ANNA).email()));
            carol.accessManagement().setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"),
                    AccessAction.USE);

            var bob = runtime.in(Scope.of(ACME, BOB));
            assertThat(bob.agentManagement().getAgents()).extracting(agent -> agent.definition().name())
                    .containsExactly("writer");
            assertThat(bob.agentManagement().findAgentByName("helpdesk")).isEmpty();
            assertThatThrownBy(() -> bob.openSession("helpdesk")).isInstanceOf(IllegalArgumentException.class);
            assertThat(runtime.in(Scope.of(ACME, ANNA)).agentManagement().getAgents())
                    .extracting(agent -> agent.definition().name()).containsExactlyInAnyOrder("helpdesk", "writer");
        }
    }
}
