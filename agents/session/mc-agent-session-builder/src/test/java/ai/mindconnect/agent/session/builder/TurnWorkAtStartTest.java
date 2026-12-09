package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.Optional;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * A runtime that starts over work an earlier one left: a turn handed back while it ran, and a call
 * whose answer was kept before the process ended and that nobody woke. Both go on by themselves in
 * the one turn service of the runtime, and their ends are told once.
 */
@Timeout(60)
class TurnWorkAtStartTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("operator")
            .description("Operates.")
            .instructions("You operate.")
            .model("any")
            .tools(List.of("deploy"))
            .build();

    private final InMemoryTaskStore tasks = new InMemoryTaskStore();
    private final InMemorySessionRepository sessions = new InMemorySessionRepository(ScopeSupplier.local());
    private final InMemorySessionMessageRepository messages = new InMemorySessionMessageRepository(
            ScopeSupplier.local(), Clock.systemUTC());
    private final ScriptedModel model = new ScriptedModel();
    private final List<TurnEvent> ends = new CopyOnWriteArrayList<>();

    private SessionId handedBackIn;
    private TurnId handedBack;
    private SessionId answeredIn;
    private TurnId answered;

    /** The stored messages, and who wants to know when a session's are read. */
    private record WatchedMessageRepository(SessionMessageRepository messages, Consumer<SessionId> onRead)
            implements SessionMessageRepository {

        @Override
        public List<StoredMessage> findBySession(SessionId session) {
            onRead.accept(session);
            return messages.findBySession(session);
        }

        @Override
        public List<StoredMessage> findByTurn(SessionId session, TurnId turn) {
            onRead.accept(session);
            return messages.findByTurn(session, turn);
        }

        @Override
        public List<StoredMessage> append(SessionId session, List<TurnMessage> appended) {
            return messages.append(session, appended);
        }

        @Override
        public void restore(SessionId session, List<StoredMessage> stored) {
            messages.restore(session, stored);
        }

        @Override
        public Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change) {
            return messages.update(session, messageId, change);
        }

        @Override
        public int deleteRange(SessionId session, long from, long to) {
            return messages.deleteRange(session, from, to);
        }
    }

    /** @param onRead told the session each time its messages are read */
    private SessionRuntime runtime(LocalTaskQueue queue, PluginRegistry registry, Consumer<SessionId> onRead) {
        SessionMessageRepository read = new WatchedMessageRepository(messages, onRead);
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model).agent(AGENT)
                .tool(Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed")))
                .plugin(Plugin.of("shared-stores", into -> {
                    into.provide(TaskQueue.class, () -> queue);
                    into.provide(SessionRepository.class, () -> sessions);
                    into.provide(SessionMessageRepository.class, () -> read);
                    into.contribute(SessionListener.class, SessionRecording.ofEvents(event -> {
                        if (event.endsTurn()) {
                            ends.add(event);
                        }
                    }));
                }))
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    /** Leaves a turn handed back, and a call that asked, its answer kept, its task still parked. */
    private void leaveWork() throws InterruptedException {
        PluginRegistry registry = new DefaultPluginRegistry();
        LocalTaskQueue queue = new LocalTaskQueue(tasks);
        try (SessionRuntime before = runtime(queue, registry, session -> { })) {
            answeredIn = before.sessionService().open(SessionSpec.of(AGENT)).id();
            model.callTool("c1", "deploy", Map.of());
            answered = before.turnService().run(TurnRequest.text(answeredIn, "Deploy it.")).id();
            SessionStore store = registry.get(SessionStore.class);
            TurnMessage question = store.messages(answeredIn).stream()
                    .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION).findFirst().orElseThrow();
            InterruptionAnswer.approve("c1").writeOnto(question, false,
                    (messageId, change) -> store.updateMessageMetadata(answeredIn, messageId, change));

            handedBackIn = before.sessionService().open(SessionSpec.of(AGENT)).id();
            model.nextRequest();
            model.hold(new CompletableFuture<>());
            handedBack = before.turnService().submit(TurnRequest.text(handedBackIn, "Hello?"), TurnListener.NOBODY);
            model.nextRequest();
            queue.close();
        }
        model.alwaysAnswer("Done.");
    }

    @Test
    void what_was_left_goes_on_by_itself_and_each_end_is_told_once() throws Exception {
        leaveWork();

        // The start reads the answered call slowly: what was handed back must not run into a half-built service.
        AtomicBoolean slow = new AtomicBoolean(true);
        try (LocalTaskQueue queue = new LocalTaskQueue(tasks);
                SessionRuntime after = runtime(queue, new DefaultPluginRegistry(), session -> {
                    if (session.equals(answeredIn) && slow.getAndSet(false)) {
                        pause();
                    }
                })) {
            assertThat(after.turnService().awaitStandstill(handedBack, Duration.ofSeconds(10)).status())
                    .isEqualTo(TurnStatus.COMPLETED);
            assertThat(after.turnService().awaitStandstill(answered, Duration.ofSeconds(10)).status())
                    .isEqualTo(TurnStatus.COMPLETED);
        }

        assertThat(ends).extracting(end -> end.turnId().orElseThrow()).containsExactlyInAnyOrder(handedBack, answered);
    }

    @Test
    void a_session_that_cannot_be_read_keeps_neither_the_runtime_from_starting_nor_the_other_work_from_going_on()
            throws Exception {
        leaveWork();

        try (LocalTaskQueue queue = new LocalTaskQueue(tasks);
                SessionRuntime after = runtime(queue, new DefaultPluginRegistry(), session -> {
                    if (session.equals(answeredIn)) {
                        throw new IllegalStateException("The messages cannot be read");
                    }
                })) {
            assertThat(after.turnService().awaitStandstill(handedBack, Duration.ofSeconds(10)).status())
                    .isEqualTo(TurnStatus.COMPLETED);
        }

        assertThat(ends).extracting(end -> end.turnId().orElseThrow()).containsExactly(handedBack);
    }

    private static void pause() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
