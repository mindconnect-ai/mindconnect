package ai.mindconnect.cli.agentclient;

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
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.agent.session.view.TurnEventViewMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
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
        return agents().find(agentId);
    }

    public List<ManagedAgent> listAgents() {
        return agents().list();
    }

    public ManagedSession startSession(AgentId agentId, UserId userId) {
        return startSession(agentId, userId, null);
    }

    /** @param workingDir the directory the session's tools work in; {@code null} for the runtime's default */
    public ManagedSession startSession(AgentId agentId, UserId userId, String workingDir) {
        SessionSpec spec = sessions().specOn(userId, agentId);
        return sessions().open(workingDir == null ? spec : spec.inDirectory(Path.of(workingDir)));
    }

    public ManagedSession changeWorkingDir(SessionId sessionId, String workingDir) {
        return changeWorkingDir(sessionId, workingDir, null);
    }

    /** @param additionalDirs the further directories the session may reach; {@code null} keeps the current ones */
    public ManagedSession changeWorkingDir(SessionId sessionId, String workingDir, List<String> additionalDirs) {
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
        return sessions().list(userId, agentId);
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
        return sessions().deleteRange(sessionId, fromSeq, toSeq);
    }

    /** Starts a turn with the message, on the agent the session keeps; {@link #follow} shows it. */
    public TurnId submit(SessionId sessionId, String userMessage) {
        return sessions().submit(TurnRequest.text(sessionId, userMessage));
    }

    /**
     * Sets a turn going and blocks until its listener is told it stands still: it has ended, or it
     * waits for an answer to something it or a session beneath it asks ({@link #openInterruptions}).
     * What happens meanwhile goes to the handler, its sub-agents' work wrapped as theirs, all of it
     * before this returns. The turn is heard from the standstill it last left, so nothing it says is
     * missed and nothing it said before is told again.
     * A sub-agent in the background that asks while the turn runs on does not stop it.
     *
     * @param starting submits or answers, and returns the turn to follow; empty when nothing was set going
     * @throws CancellationException if the turn was cancelled
     * @throws RuntimeException      with the turn's error if it broke off
     */
    public void follow(Supplier<Optional<TurnId>> starting, Consumer<TurnEventView> eventHandler) {
        Optional<TurnId> started = starting.get();
        if (started.isEmpty()) {
            return;
        }
        TurnId turnId = started.get();
        TurnEventViewMapper mapper = new TurnEventViewMapper(turnId);
        CompletableFuture<Turn> standstill = new CompletableFuture<>();
        Turn turn;
        // Past the standstill the turn is another listener's: an answer sets it going again.
        try (Subscription following = turns().follow(turnId, new TurnListener() {
            @Override
            public void event(TurnEvent event) {
                if (!standstill.isDone()) {
                    mapper.view(event).ifPresent(eventHandler);
                }
            }

            @Override
            public void delta(TurnDelta delta) {
                if (!standstill.isDone()) {
                    eventHandler.accept(mapper.view(delta));
                }
            }

            @Override
            public void waiting(Turn stopped) {
                standstill.complete(stopped);
            }

            @Override
            public void ended(Turn stopped) {
                standstill.complete(stopped);
            }
        })) {
            turn = standstill.join();
        }
        if (turn.status() == TurnStatus.CANCELLED) {
            throw new CancellationException("The turn was cancelled");
        }
        if (turn.status() == TurnStatus.FAILED) {
            throw new RuntimeException(turn.failure().map(TurnFailure::message).orElse("The turn failed"));
        }
    }

    /**
     * What waits for an answer in the session and every session beneath it — a sub-agent's too, also
     * one in the background after the turn that started it has ended — oldest first.
     */
    public List<Interruption> openInterruptions(SessionId sessionId) {
        return turns().openInterruptions(sessionId);
    }

    /**
     * Answers what waits in the session tree; each turn that waited goes on with its answers.
     *
     * @return the turns to follow and the answers nothing waited for any more
     */
    public AnswerDelivery answer(SessionId sessionId, List<InterruptionAnswer> answers) {
        return turns().answer(sessionId, answers);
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
