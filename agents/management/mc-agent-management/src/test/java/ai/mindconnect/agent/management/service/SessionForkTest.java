package ai.mindconnect.agent.management.service;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.plugin.memory.ConversationSummary;
import ai.mindconnect.agent.plugin.memory.SessionSummaryStore;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A fork starts where its source stands, as the same kind of managed session, and goes its own way. */
class SessionForkTest {

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);
    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));

    private final SessionRepository sessions = new InMemorySessionRepository(SCOPE);
    private final DefaultSessionStore store = new DefaultSessionStore(sessions,
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final AgentRepository agents = new InMemoryAgentRepository(SCOPE);
    /** The turn under way, per session, as the turn service would tell. */
    private final Map<SessionId, Turn> running = new HashMap<>();
    private final SessionLifecycle lifecycle = LifecyclePublisher.lifecycle(sessions,
            session -> Optional.ofNullable(running.get(session)), session -> SessionStatus.IDLE, List.of());
    private final SessionManagement management = new RepositorySessionManagement(sessions, store, agents,
            SessionDirectoryPolicy.unrestricted(), lifecycle, ScopeSupplier.local());
    /** Told on the listener's own thread, in the order things happened. */
    private final List<SessionLifecycleEvent> told = new CopyOnWriteArrayList<>();

    private ManagedSession chat() {
        lifecycle.listen(ADA, told::add);
        ManagedSession source = management.createSession(SessionSpec.of(ADA, HELPER)
                .withDirectories(new ai.mindconnect.agent.loop.domain.SessionDirectories(java.util.Optional.of(Path.of("/work/project")), List.of(Path.of("/work/docs")))));
        management.rename(source.id(), "Vendor review");
        // Told on another thread: once the rename is heard, nothing of opening and naming comes late.
        await(event -> event instanceof SessionLifecycleEvent.Renamed renamed && renamed.sessionId().equals(source.id()));
        return source;
    }

    /** Waits until the user has been told such an event; the listener hears on a thread of its own. */
    private void await(Predicate<SessionLifecycleEvent> event) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (told.stream().noneMatch(event)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Not told in time; told: " + told);
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting to be told", e);
            }
        }
    }

    private void turn(SessionId session, TurnId turn, String asked, String answered) {
        store.append(session, List.of(TurnMessage.user(asked).inTurn(turn), TurnMessage.assistant(answered).inTurn(turn)));
    }

    private List<String> texts(SessionId session) {
        return store.findMessages(session).stream().map(TurnMessage::text).toList();
    }

    @Test
    void a_fork_starts_with_every_whole_turn_and_is_the_same_kind_of_session() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        turn(source.id(), TurnId.of("t2"), "Which is cheapest?", "B.");
        told.clear();

        ManagedSession fork = management.fork(source.id());

        assertThat(texts(fork.id())).containsExactly("List the vendors.", "A, B, C.", "Which is cheapest?", "B.");
        assertThat(fork.userId()).isEqualTo(ADA);
        assertThat(fork.parentId()).isEmpty();
        assertThat(fork.directories()).isEqualTo(new SessionDirectories(Optional.of(Path.of("/work/project")), List.of(Path.of("/work/docs"))));
        assertThat(fork.title()).contains("Vendor review (fork)");
        await(SessionLifecycleEvent.Opened.class::isInstance);
        assertThat(told).singleElement().isInstanceOf(SessionLifecycleEvent.Opened.class);
    }

    @Test
    void a_turn_still_under_way_goes_along_with_its_finished_steps_and_without_the_call_that_runs() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        TurnId t2 = TurnId.of("t2");
        store.append(source.id(), List.of(TurnMessage.user("Check B's terms.").inTurn(t2),
                TurnMessage.toolCalls(List.of(ToolCall.of("c1", "web_search", Map.of()))).inTurn(t2),
                TurnMessage.toolResult("c1", "web_search", "B: 30 days net.", false).inTurn(t2),
                TurnMessage.user("Also C.").withMetadata(Map.of(SessionStreamEvent.Steered.STEERING, true)).inTurn(t2),
                TurnMessage.toolCalls(List.of(ToolCall.of("c2", "web_search", Map.of()),
                        ToolCall.of("c3", "web_search", Map.of()))).inTurn(t2),
                TurnMessage.toolResult("c2", "web_search", "C: 60 days net.", false).inTurn(t2)));
        running.put(source.id(), new Turn(t2, Optional.empty(), source.id(), HELPER, TurnStatus.RUNNING,
                List.of(), Optional.empty(), Optional.empty()));

        ManagedSession child = management.forkAsChild(source.id());

        assertThat(texts(child.id())).containsExactly("List the vendors.", "A, B, C.", "Check B's terms.", "",
                "B: 30 days net.", "Also C.");
        assertThat(store.findMessages(child.id()).getLast().metadata()).containsEntry(SessionStreamEvent.Steered.STEERING, true);
        assertThat(texts(management.fork(source.id()).id())).isEqualTo(texts(child.id()));
        assertThat(texts(source.id())).hasSize(8);
    }

    @Test
    void fork_and_source_go_their_own_ways() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        ManagedSession fork = management.fork(source.id());

        turn(source.id(), TurnId.of("t2"), "Drop A.", "B, C.");
        turn(fork.id(), TurnId.of("t3"), "Drop C.", "A, B.");

        assertThat(texts(source.id())).containsExactly("List the vendors.", "A, B, C.", "Drop A.", "B, C.");
        assertThat(texts(fork.id())).containsExactly("List the vendors.", "A, B, C.", "Drop C.", "A, B.");
    }

    @Test
    void a_fork_as_child_has_its_source_as_parent_and_is_among_its_children() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        told.clear();

        ManagedSession child = management.forkAsChild(source.id());

        assertThat(child.parentId()).contains(source.id());
        assertThat(management.getChildSessions(source.id())).extracting(ManagedSession::id).containsExactly(child.id());
        assertThat(texts(child.id())).containsExactly("List the vendors.", "A, B, C.");
        // Under another session, as for open: no list of the user's grows by it. The user hears in order,
        // so once a later rename of the source is heard, whatever the fork told would have been heard too.
        management.rename(source.id(), "Vendor review, forked");
        await(SessionLifecycleEvent.Renamed.class::isInstance);
        assertThat(told).singleElement().isEqualTo(new SessionLifecycleEvent.Renamed(source.id(), "Vendor review, forked"));
    }

    @Test
    void a_fork_of_a_session_on_a_stored_agent_keeps_the_sessions_definition() {
        ManagedAgent stored = agents.insert(new ManagedAgent(AgentId.of("helper"), HELPER, Optional.empty(), Optional.empty(),
                Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 0));
        ManagedSession source = management.createSession(stored.sessionSpec(ADA));
        agents.update(stored.id(), agent -> agent.withDefinition(HELPER.withInstructions("Help in German.")));

        ManagedSession fork = management.fork(source.id());

        assertThat(fork.agent()).contains(new SessionAgent(stored.definition(), false,
                Optional.of(SessionAgent.Outdated.AGENT_CHANGED)));
        assertThat(fork.agentId()).contains(stored.id());
    }

    @Test
    void a_fork_taken_up_on_the_agent_as_it_is_now_has_the_history_and_the_new_definition() {
        ManagedAgent stored = agents.insert(new ManagedAgent(AgentId.of("helper"), HELPER, Optional.empty(), Optional.empty(),
                Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 0));
        ManagedSession source = management.createSession(stored.sessionSpec(ADA));
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        management.changeAgent(source.id(), HELPER.withModel("gpt-other"));
        AgentDefinition edited = HELPER.withInstructions("Help in German.");
        agents.update(stored.id(), agent -> agent.withDefinition(edited));

        ManagedSession fork = management.useAgent(management.fork(source.id()).id(), stored.id());

        assertThat(texts(fork.id())).containsExactly("List the vendors.", "A, B, C.");
        assertThat(fork.agent()).as("the agent's definition, without the source's own changes")
                .contains(new SessionAgent(edited.withSource(AgentSource.MANAGED), false, Optional.empty()));
        assertThat(management.getSession(source.id()).agent())
                .contains(new SessionAgent(HELPER.withModel("gpt-other"), true,
                        Optional.of(SessionAgent.Outdated.AGENT_CHANGED)));
    }

    @Test
    void the_summary_goes_along_only_where_the_fork_has_what_it_sums_up() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        String through = store.findMessages(source.id()).get(1).id();
        SessionSummaryStore summaries = new SessionSummaryStore(() -> store);
        summaries.save(source.id(), new ConversationSummary("Vendors listed.", through));

        assertThat(summaries.findBySessionId(management.fork(source.id()).id())).contains(new ConversationSummary("Vendors listed.", through));

        summaries.save(source.id(), new ConversationSummary("More.", "a-message-nobody-has"));
        assertThat(summaries.findBySessionId(management.fork(source.id()).id())).isEmpty();
    }

    @Test
    void the_names_of_the_sources_sub_agent_sessions_stay_with_it() {
        ManagedSession source = chat();
        store.update(source.id(), session -> session.withMetadata(Session.SUB_AGENT_SESSION_NAMES, List.of("verifier-1")));

        assertThat(management.fork(source.id()).metadata()).doesNotContainKey(Session.SUB_AGENT_SESSION_NAMES);
        assertThat(management.forkAsChild(source.id()).metadata()).doesNotContainKey(Session.SUB_AGENT_SESSION_NAMES);
        assertThat(management.getSession(source.id()).metadata())
                .containsEntry(Session.SUB_AGENT_SESSION_NAMES, List.of("verifier-1"));
    }

    @Test
    void the_status_kept_for_the_source_stays_with_it() {
        ManagedSession source = chat();
        store.update(source.id(), session -> session.withMetadata(ManagedSession.STATUS, "NEEDS_APPROVAL"));

        assertThat(management.fork(source.id()).metadata()).doesNotContainKey(ManagedSession.STATUS);
        assertThat(management.fork(source.id()).status()).isEqualTo(SessionStatus.IDLE);
    }

    @Test
    void what_waits_for_the_source_stays_with_it() {
        ManagedSession source = chat();
        turn(source.id(), TurnId.of("t1"), "List the vendors.", "A, B, C.");
        store.updateSteering(source.id(), steering -> steering.with(new WaitingMessage(
                "m1", WaitingMessage.Kind.STEERING, TurnId.of("t1"), java.util.List.of(ai.mindconnect.agent.loop.domain.ContentPart.text("Skip C.")),
                Instant.now())));

        ManagedSession fork = management.fork(source.id());

        assertThat(store.getSteering(fork.id()).waiting()).isEmpty();
        assertThat(store.getSteering(source.id()).waiting()).hasSize(1);
    }
}
