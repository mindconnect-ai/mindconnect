package ai.mindconnect.agent.cli.agentclient;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.agent.session.view.TurnViewListener;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * What the CLI asks of the agent runtime in this process: every call asks the
 * {@link PluginRegistry} the application built. The CLI does not create or
 * edit agents: that happens in the admin UI or over the REST API.
 */
public class AgentClient {

    private final PluginRegistry registry;

    public AgentClient(PluginRegistry registry) {
        this.registry = registry;
    }

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }

    private SessionManagement sessions() {
        return registry.get(SessionManagement.class);
    }

    private TurnService turns() {
        return registry.get(TurnService.class);
    }

    public Optional<ManagedAgent> findAgent(AgentId agentId) {
        return agents().findAgentById(agentId);
    }

    public List<ManagedAgent> listAgents() {
        return agents().getAgents();
    }

    public ManagedSession startSession(AgentId agentId, UserId userId) {
        return startSession(agentId, userId, null);
    }

    /** @param workingDir the directory the session's tools work in; {@code null} for the runtime's default */
    public ManagedSession startSession(AgentId agentId, UserId userId, String workingDir) {
        SessionSpec spec = agents().findAgentById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentId.value()))
                .sessionSpec(userId);
        return sessions().createSession(workingDir == null ? spec : spec.inDirectory(Path.of(workingDir)));
    }

    public ManagedSession changeDirectories(SessionId sessionId, String workingDir) {
        return changeDirectories(sessionId, workingDir, null);
    }

    /** @param additionalDirs the further directories the session may reach; {@code null} keeps the current ones */
    public ManagedSession changeDirectories(SessionId sessionId, String workingDir, List<String> additionalDirs) {
        ManagedSession current = sessions().getSession(sessionId);
        return sessions().changeDirectories(sessionId, new SessionDirectories(
                workingDir == null || workingDir.isBlank() ? Optional.empty() : Optional.of(Path.of(workingDir)),
                additionalDirs == null ? current.directories().additionalDirectories()
                        : additionalDirs.stream().map(Path::of).toList()));
    }

    /**
     * A directory as typed after {@code /cd} or {@code /add-dir}, as an existing absolute path: a
     * relative one is meant from where the session works, not from where the CLI was started. Whether
     * the session may use it is decided when it is given to the session.
     *
     * @throws IllegalArgumentException if there is no such directory
     */
    public String directory(ManagedSession session, String input) {
        return WorkingDirPolicy.unrestricted().validateRelativeTo(input, session.directories().workingDirectory().orElse(null));
    }

    public List<ManagedSession> listSessions(AgentId agentId, UserId userId) {
        return sessions().getSessions(userId, agentId);
    }

    public List<ManagedMessage> loadHistory(SessionId sessionId) {
        return sessions().getMessages(sessionId);
    }

    public void deleteSession(SessionId sessionId) {
        sessions().delete(sessionId);
    }

    /** @return how many messages with a sequence number in {@code [fromSeq, toSeq]} were deleted */
    public int deleteMessages(SessionId sessionId, int fromSeq, int toSeq) {
        if (fromSeq > toSeq) {
            throw new IllegalArgumentException("fromSeq must be <= toSeq");
        }
        return sessions().deleteMessagesInRange(sessionId, fromSeq, toSeq);
    }

    /**
     * Starts a turn with the message, on the agent the session keeps, and blocks until it stands
     * still: it has ended, or it waits for an answer to something it or a session beneath it asks
     * ({@link #openInterruptions}). What happens meanwhile goes to the handler, its sub-agents' work
     * wrapped as theirs, all of it before this returns. A sub-agent in the background that asks
     * while the turn runs on does not stop it.
     *
     * @param started told the turn before it runs, for whoever may cancel it meanwhile
     * @throws CancellationException if the turn was cancelled
     * @throws RuntimeException      with the turn's error if it broke off
     */
    public void submit(SessionId sessionId, String userMessage, Consumer<TurnId> started,
                       Consumer<TurnEventView> eventHandler) {
        ShownTurn shown = new ShownTurn(started, eventHandler, Set.of());
        turns().submit(TurnRequest.text(sessionId, userMessage), shown);
        shown.await();
    }

    /**
     * One turn shown to its first standstill, where its listener lets go: an answer sets it going
     * again. A turn that goes on with answers may be told once more as waiting for what was just
     * answered, by a stop that was on its way when the answers came; that is no standstill.
     */
    private static final class ShownTurn extends TurnViewListener {

        private final Consumer<TurnId> started;
        private final Consumer<TurnEventView> eventHandler;
        private final Set<String> answered;
        private final CompletableFuture<Turn> standstill = new CompletableFuture<>();
        private volatile Subscription place;

        /** @param answered the ids of the interruptions the turn goes on with; none for a turn that starts */
        ShownTurn(Consumer<TurnId> started, Consumer<TurnEventView> eventHandler, Set<String> answered) {
            this.started = started;
            this.eventHandler = eventHandler;
            this.answered = answered;
        }

        @Override
        public void onListening(TurnId turnId, Subscription place) {
            super.onListening(turnId, place);
            this.place = place;
            started.accept(turnId);
        }

        @Override
        protected void view(TurnEventView view) {
            if (!standstill.isDone()) {
                eventHandler.accept(view);
            }
        }

        @Override
        public void onWaiting(Turn stopped) {
            if (!stopped.interruptions().stream().map(Interruption::id).allMatch(answered::contains)) {
                onEnded(stopped);
            }
        }

        @Override
        public void onEnded(Turn stopped) {
            place.close();
            standstill.complete(stopped);
        }

        void await() {
            Turn turn = standstill.join();
            if (turn.status() == TurnStatus.CANCELLED) {
                throw new CancellationException("The turn was cancelled");
            }
            if (turn.status() == TurnStatus.FAILED) {
                throw new RuntimeException(turn.failure().map(TurnFailure::message).orElse("The turn failed"));
            }
        }
    }

    /**
     * What waits for an answer in the session and every session beneath it — a sub-agent's too, also
     * one in the background after the turn that started it has ended — oldest first.
     */
    public List<Interruption> openInterruptions(SessionId sessionId) {
        return turns().getOpenInterruptions(sessionId);
    }

    /**
     * Answers what waits in the session tree; each turn that waited goes on with its answers. The
     * turn the first answer to an open question is given through is shown as {@link #submit} shows a
     * turn, until it stands still: it is listened to before the answers are given, so nothing of how
     * it goes on is missed. Returns at once where that turn took no answer.
     *
     * @return the turns that took the answers and the answers nothing waited for any more
     */
    public AnswerDelivery submitResume(SessionId sessionId, List<InterruptionAnswer> answers, Consumer<TurnId> started,
                                       Consumer<TurnEventView> eventHandler) {
        ShownTurn shown = new ShownTurn(started, eventHandler,
                answers.stream().map(InterruptionAnswer::interruptionId).collect(Collectors.toSet()));
        Optional<TurnId> goesOn = answeredThrough(sessionId, answers);
        Optional<Subscription> following = goesOn.map(turnId -> turns().listen(turnId, shown));
        AnswerDelivery delivery = turns().submitResume(sessionId, answers);
        if (goesOn.filter(delivery.turns()::contains).isPresent()) {
            shown.await();
        } else {
            following.ifPresent(Subscription::close);
        }
        return delivery;
    }

    /**
     * The turn the first of the answers to an open question is given through, which goes on with it:
     * the turn that asked, or the one above it that waits for it — the turn without a parent.
     */
    private Optional<TurnId> answeredThrough(SessionId sessionId, List<InterruptionAnswer> answers) {
        List<Interruption> open = turns().getOpenInterruptions(sessionId);
        Optional<TurnId> turnId = answers.stream()
                .flatMap(answer -> open.stream().filter(asked -> asked.id().equals(answer.interruptionId())))
                .map(Interruption::turnId).findFirst();
        for (Optional<TurnId> parent = turnId.flatMap(this::parentOf); parent.isPresent();
                parent = turnId.flatMap(this::parentOf)) {
            turnId = parent;
        }
        return turnId;
    }

    private Optional<TurnId> parentOf(TurnId turnId) {
        return turns().findTurn(turnId).flatMap(Turn::parentId);
    }

    /** The session's turn that waits for an answer: a message sent now would stand in line behind it. */
    public Optional<TurnId> waitingTurn(SessionId sessionId) {
        return turns().findUnfinishedTurn(sessionId).filter(Turn::waitsForAnswer).map(Turn::id);
    }

    /** Tells the turn to stop; it ends cancelled at the next point it can. */
    public void cancel(TurnId turnId) {
        turns().cancel(turnId);
    }

    public WorkingMemory workingMemory(SessionId sessionId) {
        return registry.get(MemoryInspection.class).inspect(sessionId);
    }

    /** @return how many messages went into the summary */
    public int compressMemory(SessionId sessionId) {
        return registry.get(MemoryCompaction.class).compact(sessionId);
    }
}
