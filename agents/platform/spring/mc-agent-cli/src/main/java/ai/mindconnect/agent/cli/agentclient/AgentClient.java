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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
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
        ShownTurn shown = new ShownTurn(started, eventHandler);
        TurnId turnId = turns().submit(TurnRequest.text(sessionId, userMessage), shown);
        shown.showUntil(turns().awaitStandstill(turnId));
    }

    /**
     * Shows a turn up to the standstill its state says, as decision 0010 has it: the turn is asked
     * where it stands, and the listener's own stop of that standstill only says that every view
     * before it has been handed on. A stop the listener hears of an earlier standstill — on its way
     * when an answer came — matches nothing and decides nothing.
     */
    private static final class ShownTurn extends TurnViewListener {

        /** How long the views may lag behind the state before the turn is shown as it stands. */
        private static final Duration CATCH_UP = Duration.ofSeconds(2);

        private final Consumer<TurnId> started;
        private final Consumer<TurnEventView> eventHandler;
        private final List<Turn> stops = new ArrayList<>();
        private volatile boolean shown;
        private volatile Subscription place;

        ShownTurn(Consumer<TurnId> started, Consumer<TurnEventView> eventHandler) {
            this.started = started;
            this.eventHandler = eventHandler;
        }

        @Override
        public void onListening(TurnId turnId, Subscription place) {
            super.onListening(turnId, place);
            this.place = place;
            started.accept(turnId);
        }

        @Override
        protected void view(TurnEventView view) {
            if (!shown) {
                eventHandler.accept(view);
            }
        }

        @Override
        public synchronized void onWaiting(Turn stopped) {
            stops.add(stopped);
            notifyAll();
        }

        @Override
        public synchronized void onEnded(Turn stopped) {
            stops.add(stopped);
            notifyAll();
        }

        /**
         * Hands on the views up to {@code standing}, lets go of the turn and says how it stands.
         *
         * @throws CancellationException if the turn was cancelled
         * @throws RuntimeException      with the turn's error if it broke off
         */
        void showUntil(Turn standing) {
            awaitStop(standing);
            shown = true;
            place.close();
            if (standing.status() == TurnStatus.CANCELLED) {
                throw new CancellationException("The turn was cancelled");
            }
            if (standing.status() == TurnStatus.FAILED) {
                throw new RuntimeException(standing.failure().map(TurnFailure::message).orElse("The turn failed"));
            }
        }

        private synchronized void awaitStop(Turn standing) {
            long deadline = System.nanoTime() + CATCH_UP.toNanos();
            try {
                for (long left = CATCH_UP.toNanos(); left > 0 && stops.stream().noneMatch(stop -> sameStandstill(stop, standing));
                        left = deadline - System.nanoTime()) {
                    TimeUnit.NANOSECONDS.timedWait(this, left);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Whether two reads of a turn stand at the same point: both ended, or both wait for the same questions. */
    private static boolean sameStandstill(Turn one, Turn other) {
        return one.id().equals(other.id()) && one.status().isFinal() == other.status().isFinal()
                && askedIds(one).equals(askedIds(other));
    }

    private static Set<String> askedIds(Turn turn) {
        return turn.interruptions().stream().map(Interruption::id).collect(Collectors.toSet());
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
     * session's own unfinished turn is shown as {@link #submit} shows a turn, until it stands still
     * anew; it is listened to before the answers are given, so nothing of how it goes on is missed.
     * Returns at once where the answers left that turn as it stood, or the session has none: an
     * answer to a sub-agent in the background goes on there by itself.
     *
     * @return the turns that took the answers and the answers nothing waited for any more
     */
    public AnswerDelivery submitResume(SessionId sessionId, List<InterruptionAnswer> answers, Consumer<TurnId> started,
                                       Consumer<TurnEventView> eventHandler) {
        Optional<Turn> before = turns().findUnfinishedTurn(sessionId);
        if (before.isEmpty()) {
            return turns().submitResume(sessionId, answers);
        }
        ShownTurn shown = new ShownTurn(started, eventHandler);
        Subscription following = turns().listen(before.get().id(), shown);
        AnswerDelivery delivery = turns().submitResume(sessionId, answers);
        Turn standing = turns().awaitStandstill(before.get().id());
        if (sameStandstill(before.get(), standing)) {
            following.close();
        } else {
            shown.showUntil(standing);
        }
        return delivery;
    }

    /**
     * The session's turn that has not ended, once the one before it has: a follow-up that stood in
     * line, or the turn the messages said into an ended turn are handed on as. Those messages wait in
     * the session until their turn stands in line, so while any wait this looks again, for at most
     * {@code patience}. Empty when the session rests.
     */
    public Optional<Turn> nextTurn(SessionId sessionId, Duration patience) {
        long deadline = System.nanoTime() + patience.toNanos();
        Optional<Turn> next = turns().findUnfinishedTurn(sessionId);
        while (next.isEmpty() && !turns().getWaitingMessages(sessionId).isEmpty() && System.nanoTime() < deadline) {
            try {
                TimeUnit.MILLISECONDS.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            next = turns().findUnfinishedTurn(sessionId);
        }
        return next;
    }

    /**
     * Shows a turn that is already underway as {@link #submit} shows the turn it starts, from now on,
     * until it stands still.
     *
     * @throws CancellationException if the turn was cancelled
     * @throws RuntimeException      with the turn's error if it broke off
     */
    public void follow(TurnId turnId, Consumer<TurnId> started, Consumer<TurnEventView> eventHandler) {
        ShownTurn shown = new ShownTurn(started, eventHandler);
        turns().listen(turnId, shown);
        shown.showUntil(turns().awaitStandstill(turnId));
    }

    /** The session's turn that waits for an answer: a message sent now would stand in line behind it. */
    public Optional<TurnId> waitingTurn(SessionId sessionId) {
        return turns().findUnfinishedTurn(sessionId).filter(Turn::waitsForAnswer).map(Turn::id);
    }

    /**
     * Says {@code text} into the session's turn that runs; it is taken up between two rounds, once the
     * calls of the model's current answer are done.
     *
     * @return whether a turn took it; {@code false} when none runs any more
     */
    public boolean steer(SessionId sessionId, String text) {
        return turns().steer(sessionId, text).isPresent();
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
