package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.scope.Scope;

/**
 * What whoever listens to a user hears, on the real runtime: the lifecycle of the user's sessions
 * that stand under no other — opened, status changed, renamed, deleted, each once — and nothing of
 * anybody else's. What a turn says cannot reach it: the listener's type has no place for it.
 */
@Timeout(30)
class UserLifecycleListenerTest {

    private static final String LEADS = "You lead.";
    private static final String OPERATES = "You operate.";
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Delegates.")
            .withInstructions(LEADS)
            .withSubAgents(List.of("operator"));
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Deploys.")
            .withInstructions(OPERATES)
            .withTools(List.of("deploy"));
    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path data;

    private final ScriptedModel operator = new ScriptedModel();
    /** Answers every turn the same; the title a session gets after its first turn has a script of its own. */
    private final ScriptedModel model = new ScriptedModel().forAgent(OPERATES, operator)
            .forRequests(request -> request.turnId().value().startsWith("session-title"),
                    new ScriptedModel().alwaysAnswer("A title"));
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final List<SessionLifecycleEvent> heard = new CopyOnWriteArrayList<>();
    private LocalManagementRuntime runtime;

    private SessionManagement assemble(boolean withTitles) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().registry(registry).modelGateway(model)
                .dataDirectory(data).agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("deploy", "Deploys.", Map.of("type", "object")), call -> "deployed"))
                .permissionRule(PermissionRule.ask("deploy"));
        runtime = (withTitles ? builder : builder.without(SessionTitleGeneratorPlugin.class)).build();
        return runtime.in(Scope.local()).sessionManagement();
    }

    @AfterEach
    void close() {
        if (runtime != null) {
            runtime.close();
        }
    }

    @Test
    void one_listener_hears_two_sessions_of_its_user_and_one_opened_after_it_listened_but_none_of_another_users()
            throws InterruptedException {
        SessionManagement management = assemble(true);
        model.alwaysAnswer("Answered.");
        Session first = stored(management.createSession(SessionSpec.of(ADA, LEAD)));
        Session second = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, LEAD));
        List<SessionLifecycleEvent> bobHeard = new CopyOnWriteArrayList<>();
        try (Subscription adas = management.listen(ADA, heard::add);
             Subscription bobs = management.listen(BOB, bobHeard::add)) {
            Session later = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, LEAD));
            Session ofBob = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(BOB, LEAD));
            for (Session session : List.of(first, second, later, ofBob)) {
                SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hello?");
            }

            for (Session session : List.of(first, second, later)) {
                await(() -> heard.contains(new SessionLifecycleEvent.StatusChanged(session.id(), SessionStatus.IDLE))
                        && heard.contains(new SessionLifecycleEvent.Renamed(session.id(), "A title")));
            }
            await(() -> bobHeard.contains(new SessionLifecycleEvent.StatusChanged(ofBob.id(), SessionStatus.IDLE)));
            // Opened before it listened: what happens in them from now on is heard, that they were opened is not.
            assertThat(heard).filteredOn(SessionLifecycleEvent.Opened.class::isInstance)
                    .containsExactly(new SessionLifecycleEvent.Opened(later));
            assertThat(heard).extracting(SessionLifecycleEvent::sessionId)
                    .contains(first.id(), second.id(), later.id()).doesNotContain(ofBob.id());
            assertThat(bobHeard).extracting(SessionLifecycleEvent::sessionId).containsOnly(ofBob.id());
        }
    }

    @Test
    void a_closed_subscription_hears_nothing_more() throws InterruptedException {
        SessionManagement management = assemble(false);
        model.alwaysAnswer("Answered.");
        List<SessionLifecycleEvent> closed = new CopyOnWriteArrayList<>();
        try (Subscription witness = management.listen(ADA, heard::add)) {
            management.listen(ADA, closed::add).close();

            Session session = stored(management.createSession(SessionSpec.of(ADA, LEAD)));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hello?");

            await(() -> heard.contains(new SessionLifecycleEvent.StatusChanged(session.id(), SessionStatus.IDLE)));
            assertThat(closed).isEmpty();
        }
    }

    @Test
    void a_session_is_heard_opened_busy_and_idle_around_its_turn_renamed_forked_and_deleted_each_once_in_that_order()
            throws InterruptedException {
        SessionManagement management = assemble(false);
        model.answer("Hello.");
        management.listen(ADA, heard::add);

        Session session = stored(management.createSession(SessionSpec.of(ADA, LEAD)));
        SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session.id(), "Hi."));
        await(() -> heard.contains(new SessionLifecycleEvent.StatusChanged(session.id(), SessionStatus.IDLE)));
        management.rename(session.id(), "Owls");
        Session fork = stored(management.fork(session.id()));
        management.delete(session.id());

        await(() -> heard.size() >= 6);
        assertThat(heard).containsExactly(
                new SessionLifecycleEvent.Opened(session),
                new SessionLifecycleEvent.StatusChanged(session.id(), SessionStatus.BUSY),
                new SessionLifecycleEvent.StatusChanged(session.id(), SessionStatus.IDLE),
                new SessionLifecycleEvent.Renamed(session.id(), "Owls"),
                new SessionLifecycleEvent.Opened(fork),
                new SessionLifecycleEvent.Deleted(session.id()));
        assertThatThrownBy(() -> management.getSession(session.id())).isInstanceOf(NotFoundException.class);
    }

    @Test
    void a_background_sub_agent_that_asks_for_approval_while_the_lead_is_idle_turns_the_top_sessions_kept_status_and_tells_its_user()
            throws InterruptedException {
        SessionManagement management = assemble(false);
        management.listen(ADA, heard::add);
        Session lead = stored(management.createSession(SessionSpec.of(ADA, LEAD)));
        CompletableFuture<Void> operatorMayAsk = new CompletableFuture<>();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                .answer("Started it.");
        operator.hold(operatorMayAsk).callTool("d1", "deploy", Map.of());

        Turn leadTurn = SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(lead.id(), "Have it run."));
        assertThat(leadTurn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService().findUnfinishedTurn(lead.id())).as("no turn of the lead is under way").isEmpty();
        operatorMayAsk.complete(null);

        SessionLifecycleEvent needsApproval =
                new SessionLifecycleEvent.StatusChanged(lead.id(), SessionStatus.NEEDS_APPROVAL);
        await(() -> heard.contains(needsApproval));
        assertThat(stored(lead.id()).metadata()).containsEntry(ManagedSession.STATUS, "NEEDS_APPROVAL");
        assertThat(management.getSessions(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        // The sub-agent's own session stands under the lead's: it keeps no status and its user hears nothing of it.
        Session below = registry.get(SessionRepository.class).findByParent(lead.id()).getFirst();
        assertThat(below.metadata()).doesNotContainKey(ManagedSession.STATUS);

        operator.answer("Ran it.");
        model.answer("Noted.");
        Turn waiting = turnService().findUnfinishedTurn(below.id()).orElseThrow();
        SessionRuntimeUnderneath.of(runtime).turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve("d1")));

        await(() -> turnService().getSessionStatus(lead.id()) == SessionStatus.IDLE
                && heard.getLast().equals(new SessionLifecycleEvent.StatusChanged(lead.id(), SessionStatus.IDLE)));
        assertThat(heard).filteredOn(needsApproval::equals).hasSize(1);
        assertThat(heard).extracting(SessionLifecycleEvent::sessionId).containsOnly(lead.id());
        assertThat(stored(lead.id()).metadata()).doesNotContainKey(ManagedSession.STATUS);
    }

    /** The session as it is kept, which is what its opening is told with. */
    private Session stored(ManagedSession session) {
        return stored(session.id());
    }

    private Session stored(SessionId sessionId) {
        return registry.get(SessionRepository.class).findById(sessionId).orElseThrow();
    }

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
