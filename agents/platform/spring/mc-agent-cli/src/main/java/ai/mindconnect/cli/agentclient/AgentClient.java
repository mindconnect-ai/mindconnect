package ai.mindconnect.cli.agentclient;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.session.api.domain.EventType;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.domain.ManagedMessage;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.domain.SessionAgent;
import ai.mindconnect.agent.management.api.domain.SessionDirectories;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;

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

    // ── Agents ──────────────────────────────────────────────────────────────

    public Optional<ManagedAgent> findAgent(AgentId agentId) {
        return agents().find(agentId);
    }

    public List<ManagedAgent> listAgents() {
        return agents().list();
    }

    // ── Sessions ────────────────────────────────────────────────────────────

    public ManagedSession startSession(AgentId agentId, UserId userId) {
        return startSession(agentId, userId, null);
    }

    /** @param workingDir the directory the session's tools work in; {@code null} for the runtime's default */
    public ManagedSession startSession(AgentId agentId, UserId userId, String workingDir) {
        return sessions().open(userId, null, new SessionAgent.Ref(agentId), null,
                new SessionDirectories(workingDir, List.of()));
    }

    public ManagedSession changeWorkingDir(SessionId sessionId, String workingDir) {
        return changeWorkingDir(sessionId, workingDir, null);
    }

    /** @param additionalDirs the further directories the session may reach; {@code null} keeps the current ones */
    public ManagedSession changeWorkingDir(SessionId sessionId, String workingDir, List<String> additionalDirs) {
        ManagedSession current = sessions().find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()));
        return sessions().changeDirectories(sessionId, new SessionDirectories(
                workingDir == null || workingDir.isBlank() ? null : workingDir,
                additionalDirs == null ? current.directories().additional() : additionalDirs));
    }

    public List<ManagedSession> listSessions(AgentId agentId, UserId userId) {
        return sessions().list(userId).stream()
                .filter(session -> session.agentId().map(agentId::equals).orElse(false))
                .toList();
    }

    public List<ManagedMessage> loadHistory(SessionId sessionId) {
        return sessions().messages(sessionId);
    }

    public void deleteSession(SessionId sessionId) {
        sessions().delete(sessionId);
    }

    /** @return how many messages with a sequence number in {@code [fromSeq, toSeq]} were deleted */
    public int deleteMessages(SessionId sessionId, int fromSeq, int toSeq) {
        if (fromSeq > toSeq) {
            throw new IllegalArgumentException("fromSeq must be <= toSeq");
        }
        return sessions().deleteMessages(sessionId, fromSeq, toSeq);
    }

    // ── Chat ────────────────────────────────────────────────────────────────

    /** Sends the message and blocks until the turn is over; what happens meanwhile goes to the handler. */
    public String chat(SessionId sessionId, String userMessage, Consumer<StreamEvent> eventHandler) {
        // A stored agent the session refers to holds as edited since.
        AgentDefinition agent = sessions().agentOf(sessionId).orElseThrow(() ->
                new IllegalStateException("Session " + sessionId.value() + " has no agent"));
        registry.get(SessionService.class).changeAgent(sessionId, agent);

        TurnId turnId = registry.get(TurnService.class).submit(TurnRequest.text(sessionId, userMessage));
        CompletableFuture<String> answer = new CompletableFuture<>();
        TurnStreamEvents translator = new TurnStreamEvents(turnId);
        // The turn's own stream tells all of it: what it and its sub-agents do, that it asks, how it ends.
        // A turn that asks waits: whoever draws the question answers it through answerApproval.
        var following = registry.get(TurnService.class).subscribe(turnId, event -> {
            if (answer.isDone()) {
                return;
            }
            translator.drawn(event).ifPresent(eventHandler);
            if (!turnId.equals(event.turnId())) {
                return;
            }
            event.as(EventType.DONE).ifPresent(done -> {
                if (done.status() == TurnStatus.CANCELLED) {
                    answer.completeExceptionally(new CancellationException("The turn was cancelled"));
                } else {
                    answer.complete(done.text() == null ? "" : done.text());
                }
            });
            event.as(EventType.ERROR).ifPresent(error ->
                    answer.completeExceptionally(error.status() == TurnStatus.CANCELLED
                            ? new CancellationException("The turn was cancelled")
                            : new RuntimeException(error.message())));
        });
        try {
            return answer.join();
        } catch (java.util.concurrent.CompletionException e) {
            throw e.getCause() instanceof RuntimeException failure ? failure : e;
        } finally {
            following.close();
        }
    }

    /**
     * Answers the approval a tool call of the session's turn waits for; the
     * turn goes on within the {@link #chat} call that reported the question.
     *
     * @param forSession with {@code approved}: the tool may run for the rest of the session
     * @return whether the question was still open
     */
    public boolean answerApproval(SessionId sessionId, String callId, boolean approved, boolean forSession) {
        Optional<Turn> running = registry.get(TurnService.class).runningTurn(sessionId);
        Optional<String> asked = running.map(Turn::interruptions).orElse(List.of()).stream()
                .filter(open -> open.call() != null && callId.equals(open.call().callId()))
                .map(Interruption::id)
                .findFirst();
        asked.ifPresent(id -> registry.get(TurnService.class).resume(running.orElseThrow().id(), List.of(
                !approved ? InterruptionAnswer.reject(id, "")
                        : forSession ? InterruptionAnswer.approveAlways(id) : InterruptionAnswer.approve(id))));
        return asked.isPresent();
    }

    /** @return whether there was a turn to cancel */
    public boolean cancelChat(SessionId sessionId) {
        Optional<Turn> running = registry.get(TurnService.class).runningTurn(sessionId);
        running.ifPresent(turn -> registry.get(TurnService.class).cancel(turn.id()));
        return running.isPresent();
    }

    // ── Memory ──────────────────────────────────────────────────────────────

    public MemoryView getWorkingMemory(SessionId sessionId) {
        WorkingMemory memory = registry.get(MemoryInspection.class).inspect(sessionId);
        List<MemoryView.Entry> sent = new ArrayList<>();
        for (int i = 0; i < memory.messages().size(); i++) {
            WorkingMemory.Entry entry = memory.messages().get(i);
            if (!entry.sent()) {
                continue;
            }
            TurnMessage.Type type = entry.message().type();
            boolean said = type == TurnMessage.Type.USER || type == TurnMessage.Type.ASSISTANT;
            sent.add(new MemoryView.Entry(said ? "CHAT" : type.name(), type == TurnMessage.Type.USER ? "USER" : "AGENT",
                    i + 1, entry.tokens(), entry.message().text(), entry.sentAs() != null, entry.sentAs()));
        }
        return new MemoryView(memory.instructions(), memory.instructionTokens(), sent, memory.totalTokens(),
                memory.contextWindowTokens().isPresent() ? memory.contextWindowTokens().getAsInt() : null);
    }

    /** @return how many messages went into the summary */
    public int compressMemory(SessionId sessionId) {
        return registry.get(MemoryCompaction.class).compact(sessionId);
    }
}
