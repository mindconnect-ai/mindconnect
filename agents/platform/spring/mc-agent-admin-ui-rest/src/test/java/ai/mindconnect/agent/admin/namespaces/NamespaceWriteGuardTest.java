package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The last question before something is written. The point of asking it here
 * as well as at the request: a write can come from a tool, a task or a
 * controller that nobody remembered to put behind the interceptor.
 */
class NamespaceWriteGuardTest {

    private static final Instant NOW = Instant.parse("2026-09-17T12:00:00Z");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId DAVID = UserId.of("david");
    private static final UserId ALICE = UserId.of("alice");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT, Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            id -> Optional.of(Email.of(id.value() + "@acme.example")), "acme.example", List.of());

    /** A store that records what reached it, so a refused write is visible as "nothing did". */
    private static final class Recording implements AgentManagement {
        final List<String> saved = new ArrayList<>();
        final List<AgentId> deleted = new ArrayList<>();

        @Override public ManagedAgent create(ManagedAgent agent) {
            saved.add(agent.definition().name());
            return agent;
        }

        @Override public ManagedAgent update(AgentId id, long expectedVersion,
                                             java.util.function.UnaryOperator<ManagedAgent> change) {
            saved.add(id.value());
            return null;
        }

        @Override public ManagedAgent update(AgentId id, java.util.function.UnaryOperator<ManagedAgent> change) {
            saved.add(id.value());
            return null;
        }

        @Override public ManagedAgent copy(AgentId id) {
            saved.add(id.value());
            return null;
        }

        @Override public void delete(AgentId id) {
            deleted.add(id);
        }

        @Override public Optional<ManagedAgent> findAgentById(AgentId id) {
            return Optional.empty();
        }

        @Override public Optional<ManagedAgent> findAgentByName(String name) {
            return Optional.empty();
        }

        @Override public List<ManagedAgent> getAgents() {
            return List.of();
        }
    }

    private final Recording store = new Recording();

    NamespaceWriteGuardTest() {
        namespaces.create("acme", "ACME", DAVID);
        namespaces.invite(ACME, DAVID, Email.of("alice@acme.example"), NamespaceRole.USER);
    }

    private AgentManagement guardedFor(Scope scope) {
        return new GuardedRepositories.ManagedAgents(store,
                NamespaceWriteGuard.deferred(() -> namespaces, () -> ScopeSupplier.fixed(scope), () -> null));
    }

    private static ManagedAgent agent() {
        return ManagedAgent.of(ai.mindconnect.agent.loop.domain.AgentDefinition.of("helper", "any")
                .withDescription("Helps")
                .withInstructions("Be helpful.")
                .withMaxRounds(10));
    }

    @Test
    void anAdminOfTheNamespaceWrites() {
        guardedFor(Scope.of(ACME, DAVID)).create(agent());

        assertThat(store.saved).containsExactly("helper");
    }

    @Test
    void aUserOfTheNamespaceDoesNot_andNothingReachesTheStore() {
        AgentManagement guarded = guardedFor(Scope.of(ACME, ALICE));

        assertThatThrownBy(() -> guarded.create(agent()))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Only an admin of 'acme'");
        assertThatThrownBy(() -> guarded.delete(AgentId.of("a1")))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(store.saved).isEmpty();
        assertThat(store.deleted).isEmpty();
    }

    @Test
    void theAgentsTheRuntimeGivesOutAreGuardedTheSame_aUserReadsAndDoesNotWrite() {
        List<String> reached = new ArrayList<>();
        var managed = new ai.mindconnect.agent.management.port.in.AgentManagement() {
            @Override public List<ai.mindconnect.agent.management.domain.ManagedAgent> getAgents() {
                reached.add("getAgents");
                return List.of();
            }
            @Override public Optional<ai.mindconnect.agent.management.domain.ManagedAgent> findAgentById(
                    AgentId id) { return Optional.empty(); }
            @Override public Optional<ai.mindconnect.agent.management.domain.ManagedAgent> findAgentByName(String name) {
                return Optional.empty();
            }
            @Override public ai.mindconnect.agent.management.domain.ManagedAgent create(
                    ai.mindconnect.agent.management.domain.ManagedAgent agent) {
                reached.add("create");
                return agent;
            }
            @Override public ai.mindconnect.agent.management.domain.ManagedAgent update(
                    AgentId id, long expectedVersion,
                    java.util.function.UnaryOperator<ai.mindconnect.agent.management.domain.ManagedAgent> change) {
                reached.add("update");
                return null;
            }
            @Override public ai.mindconnect.agent.management.domain.ManagedAgent update(AgentId id,
                    java.util.function.UnaryOperator<ai.mindconnect.agent.management.domain.ManagedAgent> change) {
                reached.add("update");
                return null;
            }
            @Override public ai.mindconnect.agent.management.domain.ManagedAgent copy(
                    AgentId id) {
                reached.add("copy");
                return null;
            }
            @Override public void delete(AgentId id) {
                reached.add("delete");
            }
        };
        var guarded = new GuardedRepositories.ManagedAgents(managed,
                NamespaceWriteGuard.deferred(() -> namespaces, () -> ScopeSupplier.fixed(Scope.of(ACME, ALICE)), () -> null));
        var id = AgentId.of("a1");

        assertThat(guarded.getAgents()).isEmpty();
        assertThatThrownBy(() -> guarded.create(null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guarded.update(id, 1, agent -> agent)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guarded.update(id, agent -> agent)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guarded.copy(id)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> guarded.delete(id)).isInstanceOf(AccessDeniedException.class);

        assertThat(reached).containsExactly("getAgents");
    }

    @Test
    void readingIsUntouched_aUserChatsWithTheAgentsOfTheirNamespace() {
        AgentManagement guarded = guardedFor(Scope.of(ACME, ALICE));

        assertThat(guarded.getAgents()).isEmpty();
        assertThat(guarded.findAgentByName("helper")).isEmpty();
        assertThat(guarded.findAgentById(AgentId.of("a1"))).isEmpty();
    }

    @Test
    void workWithNoUserBehindItPasses_orAnInstallationCouldNotSeedItself() {
        guardedFor(Scope.of(ACME, null)).create(agent());

        assertThat(store.saved).as("the initial data loader, a migration, the runtime warming up")
                .containsExactly("helper");
    }

    @Test
    void theOpenDefaultNamespaceMakesEverybodyAnAdmin_soNothingChangesForASingleUserInstall() {
        guardedFor(Scope.of(Namespace.DEFAULT, ALICE)).create(agent());

        assertThat(store.saved).containsExactly("helper");
    }

    @Test
    void withTheRuntimesAccessGuardThePolicyDecidesAndItsNoIsAForbidden() {
        AccessGuard onlyHelpers = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return what.equals(AccessResource.Agent.of("helper"));
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return allows(action, what);
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new ai.mindconnect.agent.access.domain.AccessDeniedException(
                            AccessPrincipal.of(Scope.of(ACME, ALICE)), action, what);
                }
            }
        };
        AgentManagement guarded = new GuardedRepositories.ManagedAgents(store, NamespaceWriteGuard.deferred(
                () -> namespaces, () -> ScopeSupplier.fixed(Scope.of(ACME, ALICE)), () -> onlyHelpers));

        guarded.create(agent());
        assertThatThrownBy(() -> guarded.create(ManagedAgent.of(ai.mindconnect.agent.loop.domain.AgentDefinition
                .of("trader", "any").withDescription("Trades").withInstructions("Trade."))))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("alice in acme may not manage Agent[name=trader, owner=null]");

        assertThat(store.saved).as("alice is no admin; the policy lets her shape the helper").containsExactly("helper");
    }
}
