package ai.mindconnect.namespace.access.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Who shapes the agents, as the registry hands them out with the access plugin installed — to the admin UI, the
 * REST API and the runtime alike: a namespace's admins do, its users read them and write nothing, and the open
 * default namespace makes everybody an admin, so that nothing changes for a single-user installation.
 */
class AgentWritesByNamespaceRoleTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId DAVID = UserId.of("david");
    private static final UserId ALICE = UserId.of("alice");

    private final ScopeSupplier scope = ScopeSupplier.withHome(ACME);
    private final AgentManagement stored = new RepositoryAgentManagement(new InMemoryAgentRepository(scope));
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final AgentManagement agents;

    AgentWritesByNamespaceRoleTest() {
        namespaces.create(ACME.value(), "Acme", DAVID);
        namespaces.invite(ACME, DAVID, namespaces.address(ALICE.value()), NamespaceRole.USER);
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(NamespaceService.class, () -> namespaces);
        registry.provide(AgentManagement.class, () -> stored);
        registry.install(new AccessPlugin());
        registry.start();
        agents = registry.get(AgentManagement.class);
    }

    @AfterEach
    void close() {
        registry.close();
    }

    private static ManagedAgent agent(String name) {
        return ManagedAgent.of(AgentDefinition.of(name, "any").withDescription("Helps").withInstructions("Be helpful."));
    }

    private <T> T as(Namespace namespace, UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(namespace, user), body);
    }

    @Test
    void the_open_default_namespace_makes_everybody_an_admin() throws Exception {
        assertThat(namespaces.defaultIsOpen()).isTrue();

        ManagedAgent created = as(Namespace.DEFAULT, ALICE, () -> agents.create(agent("helper")));
        as(Namespace.DEFAULT, ALICE, () -> agents.update(created.id(), created.version(),
                stored -> stored.withDefinition(stored.definition().withDescription("Helps more"))));
        as(Namespace.DEFAULT, ALICE, () -> agents.copy(created.id()));

        assertThat(as(Namespace.DEFAULT, ALICE, stored::getAgents)).hasSize(2)
                .allSatisfy(agent -> assertThat(agent.definition().description()).isEqualTo("Helps more"));
        assertThatThrownBy(() -> as(ACME, ALICE, () -> agents.create(agent("helper"))))
                .as("in a namespace of their own she is a user").isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void the_runtimes_get_agents_copy_and_update_are_guarded_the_same_a_user_reads_and_writes_nothing() throws Exception {
        ManagedAgent helper = as(ACME, DAVID, () -> agents.create(agent("helper")));

        assertThat(as(ACME, ALICE, agents::getAgents)).extracting(agent -> agent.definition().name())
                .containsExactly("helper");
        assertThatThrownBy(() -> as(ACME, ALICE, () -> agents.create(agent("other"))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(ACME, ALICE, () -> agents.update(helper.id(), helper.version(),
                stored -> stored.withDefinition(stored.definition().withDescription("Mine now")))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(ACME, ALICE, () -> agents.copy(helper.id())))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(ACME, ALICE, () -> {
            agents.delete(helper.id());
            return null;
        })).isInstanceOf(AccessDeniedException.class);

        assertThat(as(ACME, DAVID, stored::getAgents)).as("nothing reached the store")
                .singleElement().satisfies(agent -> {
                    assertThat(agent.definition().description()).isEqualTo("Helps");
                    assertThat(agent.version()).isEqualTo(helper.version());
                });
    }
}
