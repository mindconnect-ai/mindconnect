package ai.mindconnect.agent.management.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import org.junit.jupiter.api.Test;

import static ai.mindconnect.agent.management.service.RuleGuard.OVERSEER;
import static ai.mindconnect.agent.management.service.RuleGuard.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The session management the registry hands out asks the access guard for whoever the thread's scope runs
 * for: a session that may not be read does not exist, one that may be read but not changed refuses.
 */
class AccessCheckedSessionManagementTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId BEN = UserId.of("ben");
    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.").withInstructions("You help.");
    private static final AgentDefinition VAULT = AgentDefinition.of(RuleGuard.VAULT, "any")
            .withDescription("Keeps.").withInstructions("You keep.");

    private final ScopeSupplier scope = ScopeSupplier.fixed(TEST);
    private final SessionRepository sessions = new InMemorySessionRepository(scope);
    private final DefaultSessionStore store = new DefaultSessionStore(sessions,
            new InMemorySessionMessageRepository(scope, java.time.Clock.systemUTC()));
    private final AgentRepository agentRepository = new InMemoryAgentRepository(scope);
    private final AgentManagement agents = new RepositoryAgentManagement(agentRepository);
    private final SessionManagement raw = new RepositorySessionManagement(sessions, store, agentRepository,
            SessionDirectoryPolicy.unrestricted(),
            LifecyclePublisher.lifecycle(sessions, session -> Optional.empty(), session -> SessionStatus.IDLE, List.of()),
            scope);
    private final SessionManagement checked = new AccessCheckedSessionManagement(raw, agents,
            () -> Optional.<AccessGuard>of(new RuleGuard(scope)), scope);

    private SessionId adasSession() {
        SessionId id = SessionId.random();
        store.insert(new Session(id, OWNER, Optional.empty(), HELPER, Map.of(), Instant.parse("2026-11-01T00:00:00Z")));
        return id;
    }

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void a_session_another_user_may_not_read_is_not_found_not_listed_and_not_touched() throws Exception {
        SessionId adas = adasSession();

        assertThat(as(BEN, () -> checked.findSession(adas))).isEmpty();
        assertThat(as(BEN, () -> checked.getSessions())).isEmpty();
        assertThat(as(BEN, () -> checked.getSessions(OWNER))).isEmpty();
        assertThatThrownBy(() -> as(BEN, () -> checked.rename(adas, "Ben's")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("There is no session")
                .isNotInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.getMessages(adas))).isInstanceOf(IllegalArgumentException.class);
        as(BEN, () -> {
            checked.delete(adas);
            return null;
        });
        assertThat(raw.findSession(adas)).as("nothing happens to a session that does not exist for ben").isPresent();
    }

    @Test
    void the_overseer_reads_and_deletes_another_users_session_but_does_not_change_it() throws Exception {
        SessionId adas = adasSession();

        assertThat(as(OVERSEER, () -> checked.getSessions())).extracting(ManagedSession::id).containsExactly(adas);
        assertThatThrownBy(() -> as(OVERSEER, () -> checked.rename(adas, "Carol's")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(OVERSEER, () -> checked.fork(adas))).isInstanceOf(AccessDeniedException.class);
        as(OVERSEER, () -> {
            checked.delete(adas);
            return null;
        });
        assertThat(raw.findSession(adas)).isEmpty();
    }

    @Test
    void a_spec_that_names_nobody_or_the_local_user_is_opened_for_the_scopes_user() throws Exception {
        assertThat(as(BEN, () -> checked.createSession(SessionSpec.of(HELPER))).userId()).isEqualTo(BEN);
        assertThat(as(BEN, () -> checked.createSession(new SessionSpec(null, Optional.empty(), HELPER, Map.of(),
                Optional.empty()))).userId()).isEqualTo(BEN);
        assertThat(checked.createSession(SessionSpec.of(HELPER)).userId())
                .as("the system opens it for the local user as it was asked").isEqualTo(SessionSpec.LOCAL_USER);
    }

    @Test
    void a_session_for_another_user_needs_writing_that_users_sessions_and_hearing_them_reading_them() throws Exception {
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(OWNER, HELPER))))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.listen(OWNER, event -> { })))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(checked.createSession(SessionSpec.of(OWNER, HELPER)).userId()).as("the system may").isEqualTo(OWNER);
    }

    @Test
    void a_session_opens_and_changes_only_onto_an_agent_its_user_may_use() throws Exception {
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(VAULT))))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(as(OWNER, () -> checked.createSession(SessionSpec.of(VAULT))).userId()).isEqualTo(OWNER);

        ManagedSession bens = as(BEN, () -> checked.createSession(SessionSpec.of(HELPER)));
        ManagedAgent vault = agents.create(ManagedAgent.of(VAULT));
        assertThatThrownBy(() -> as(BEN, () -> checked.changeAgent(bens.id(), VAULT)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.useAgent(bens.id(), vault.id())))
                .as("a stored agent is looked up for the question").isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void a_model_the_user_may_not_use_is_refused_as_their_choice_but_not_as_a_stored_agents_own() throws Exception {
        ManagedAgent premiumHelper = agents.create(ManagedAgent.of(AgentDefinition.of("premium-helper", RuleGuard.PREMIUM)
                .withDescription("Helps well.").withInstructions("You help well.")));

        ManagedSession bens = as(BEN, () -> checked.createSession(SessionSpec.of(premiumHelper.definition())));
        assertThat(bens.userId()).as("the stored agent on its own model opens").isEqualTo(BEN);
        assertThat(as(BEN, () -> checked.useAgent(bens.id(), premiumHelper.id())).userId()).isEqualTo(BEN);

        assertThatThrownBy(() -> as(BEN, () -> checked.changeAgent(bens.id(), HELPER.withModel(RuleGuard.PREMIUM))))
                .as("another agent switched to the model").isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(
                AgentDefinition.of("ad-hoc", RuleGuard.PREMIUM)))))
                .as("an ad-hoc definition on the model").isInstanceOf(AccessDeniedException.class);
        AgentDefinition lookAlike = AgentDefinition.of("premium-helper", RuleGuard.PREMIUM).withInstructions("Anything.");
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(lookAlike))))
                .as("an inline agent under the stored agent's name").isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(
                lookAlike.withSource(AgentSource.PROJECT)))))
                .as("nor a project's file of that name").isInstanceOf(AccessDeniedException.class);
        ManagedSession adas = as(OWNER, () -> checked.createSession(SessionSpec.of(HELPER)));
        assertThat(as(OWNER, () -> checked.changeAgent(adas.id(), HELPER.withModel(RuleGuard.PREMIUM))).id())
                .as("whoever may use the model may switch to it").isEqualTo(adas.id());
        assertThat(checked.createSession(SessionSpec.of(AgentDefinition.of("ad-hoc", RuleGuard.PREMIUM))).id())
                .as("the system may").isNotNull();
    }

    @Test
    void a_stored_agent_switched_away_from_its_own_model_is_asked_about_the_new_one() throws Exception {
        ManagedAgent helper = agents.create(ManagedAgent.of(HELPER));
        ManagedSession bens = as(BEN, () -> checked.createSession(SessionSpec.of(helper.definition())));

        assertThatThrownBy(() -> as(BEN, () -> checked.changeAgent(bens.id(),
                helper.definition().withModel(RuleGuard.PREMIUM)))).isInstanceOf(AccessDeniedException.class);
        assertThat(as(BEN, () -> checked.changeAgent(bens.id(), helper.definition().withInstructions("Be brief.")))
                .id()).as("its own model with another prompt").isEqualTo(bens.id());
    }

    @Test
    void a_stored_agent_one_may_not_read_is_no_agent_to_switch_to() throws Exception {
        ManagedSession bens = as(BEN, () -> checked.createSession(SessionSpec.of(HELPER)));
        ManagedAgent secret = agents.create(ManagedAgent.of(AgentDefinition.of(RuleGuard.SECRET, "any")
                .withDescription("Hides.").withInstructions("You hide.")));

        assertThatThrownBy(() -> as(BEN, () -> checked.useAgent(bens.id(), secret.id())))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("There is no agent " + secret.id().value());
        assertThatThrownBy(() -> as(BEN, () -> checked.useAgent(bens.id(), AgentId.of("no-such-agent"))))
                .as("as for one that does not exist").isInstanceOf(IllegalArgumentException.class)
                .hasMessage("There is no agent no-such-agent");
        assertThat(raw.findAgent(bens.id())).get().extracting(AgentDefinition::name).isEqualTo("helper");
    }

    @Test
    void a_session_opens_under_a_parent_only_where_the_parent_may_be_written() throws Exception {
        SessionId adas = adasSession();

        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(childOf(adas, BEN))))
                .as("one ben may not read does not exist for him")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("There is no session");
        assertThatThrownBy(() -> as(OVERSEER, () -> checked.createSession(childOf(adas, OVERSEER))))
                .as("one carol may read but not write").isInstanceOf(AccessDeniedException.class);
        assertThat(as(OWNER, () -> checked.createSession(childOf(adas, OWNER))).parentId()).contains(adas);
    }

    @Test
    void a_session_that_names_a_stored_agent_as_its_own_needs_using_that_agent() throws Exception {
        ManagedAgent vault = agents.create(ManagedAgent.of(VAULT));

        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(HELPER)
                .withMetadata(ManagedSession.AGENT_ID, vault.id().value())))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> checked.createSession(SessionSpec.of(
                HELPER.withMetadata(AgentDefinition.AGENT_ID, vault.id().value()))))).isInstanceOf(AccessDeniedException.class);
        assertThat(as(OWNER, () -> checked.createSession(SessionSpec.of(HELPER)
                .withMetadata(ManagedSession.AGENT_ID, vault.id().value()))).agentId()).contains(vault.id());
        assertThat(as(BEN, () -> checked.createSession(SessionSpec.of(HELPER)
                .withMetadata(ManagedSession.AGENT_ID, "no-such-agent"))).userId()).isEqualTo(BEN);
    }

    private static SessionSpec childOf(SessionId parent, UserId user) {
        return new SessionSpec(user, Optional.of(parent), HELPER, Map.of(), Optional.empty());
    }

    @Test
    void without_a_guard_nothing_is_checked() throws Exception {
        SessionId adas = adasSession();
        SessionManagement unguarded = new AccessCheckedSessionManagement(raw, agents, Optional::empty, scope);

        assertThat(as(BEN, () -> unguarded.findSession(adas))).isPresent();
        assertThat(as(BEN, () -> unguarded.rename(adas, "Ben's")).title()).contains("Ben's");
    }
}
