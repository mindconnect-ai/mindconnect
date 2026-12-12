package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * A turn and its task are the same thing seen twice — this class is the one
 * place that knows how. The task's id is the turn's id. What a turn IS and
 * never changes is in the task's payload: its session, the agent and the
 * model settings it was accepted with. How it stands is the task itself and
 * the tasks of its calls: its status, the outcome it ended with, and whether
 * anything of it still works. What it asks is in its session: the questions
 * of its calls that have no answer, while those calls wait.
 *
 * <p>So there is no record of a turn next to its task that could disagree
 * with it: {@link #turn} reads the task as it is at that moment.
 */
final class TurnTaskMapper {

    static final String TYPE = "turn";

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() { };

    static final String SESSION_ID = "sessionId";
    private static final String USER_MESSAGE = "userMessage";
    private static final String AGENT = "agent";
    /** Payload: the turn of the same session this one has to wait for; absent for the first. */
    private static final String AFTER = "after";
    /**
     * Payload of a sub-agent's turn started in the background: the turn whose call started it.
     * That turn is no parent of this one, which runs on alone once the call is over.
     */
    static final String STARTED_BY = "startedBy";

    /**
     * State: the turn has begun to run. A task parked without it stands in its session's line, and
     * one cancelled without it was withdrawn there.
     */
    static final String BEGUN = "begun";
    /** State of a finished turn task: how its turn ended. */
    static final String STATUS = "status";
    private static final String OUTCOME = "outcome";
    /**
     * State of a failed turn task: the {@link TurnFailure.Kind} of its failure, by name; without it
     * the failure reads as {@link TurnFailure.Kind#OTHER}. Its message is the task's failure.
     */
    private static final String FAILURE_KIND = "failureKind";

    private static final TurnMessageConverter MESSAGES = new TurnMessageConverter();

    private final TaskQueue queue;
    private final ScopeSupplier scope;
    private final SessionTurnOrder order;
    private final ObjectMapper json;
    private final SessionStore sessionStore;

    /**
     * @param order        the sessions' lines of turns, which say where a turn whose task is forgotten stood
     * @param json         the runtime's mapper, which the session stores write the agent with too
     * @param sessionStore where the turns' messages are, which say what their calls ask
     */
    TurnTaskMapper(TaskQueue queue, ScopeSupplier scope, SessionTurnOrder order, ObjectMapper json,
                   SessionStore sessionStore) {
        this.queue = queue;
        this.scope = scope;
        this.order = order;
        this.json = json;
        this.sessionStore = sessionStore;
    }

    /**
     * Puts the task that runs this turn on the queue, as whoever is current now.
     *
     * @param after     the turn of the same session that has to end first
     * @param startedBy for a sub-agent's turn started in the background, the turn whose call started it
     */
    void submit(TurnAcceptor.Accepted accepted, Optional<TurnId> after, Optional<TurnId> startedBy) {
        // Noted here, where the caller's namespace and user are current; the workers that run the turn bind them again.
        queue.submit(submission(accepted, after, CallerBoundWorker.caller(scope), startedBy));
    }


    /**
     * The task that runs this turn.
     *
     * @param after  the turn of the same session that has to end first
     * @param caller    in whose namespace and as whom the turn runs, see {@link CallerBoundWorker}
     * @param startedBy for a sub-agent's turn started in the background, the turn whose call started it
     */
    TaskSubmission submission(TurnAcceptor.Accepted accepted, Optional<TurnId> after, Map<String, Object> caller,
                              Optional<TurnId> startedBy) {
        Turn turn = accepted.turn();
        Map<String, Object> payload = new LinkedHashMap<>();
        after.ifPresent(previous -> payload.put(AFTER, previous.value()));
        startedBy.ifPresent(callerTurn -> payload.put(STARTED_BY, callerTurn.value()));
        payload.putAll(caller);
        payload.put(SESSION_ID, turn.sessionId().value());
        payload.put(USER_MESSAGE, MESSAGES.toJson(accepted.userMessage()));
        payload.put(AGENT, json.convertValue(turn.agent(), JSON_OBJECT));
        return TaskSubmission.of(TYPE, payload).withId(turn.id().value());
    }

    /** The name of the agent the task's turn runs; {@code null} for a payload without one. */
    static String agentName(TaskRecord task) {
        return task.payload().get(AGENT) instanceof Map<?, ?> agent && agent.get("name") instanceof String name
                ? name : null;
    }

    @SuppressWarnings("unchecked")
    static TurnMessage userMessage(TaskRecord task) {
        return MESSAGES.fromJson((Map<String, Object>) task.payload().get(USER_MESSAGE));
    }

    /**
     * The task this turn waits for: the turn before it while that one has not ended, then the task
     * that closes the calls that turn was stopped with ({@link TurnCloseWorker}), so what closes an
     * earlier turn is written before this one writes anything; empty once the way is free. A
     * turn cancelled while it stood in line is passed over: it held its place, not the turns
     * before it, which may still run.
     */
    Optional<String> stillAhead(TaskRecord task) {
        SessionId sessionId = SessionId.of((String) task.payload().get(SESSION_ID));
        Optional<TurnId> lastBegun = order.lastBegun(sessionId);
        if (lastBegun.filter(begun -> begun.value().equals(task.id())).isPresent()) {
            return Optional.empty();                    // it has begun: whatever stood before it has ended
        }
        Optional<TurnId> aheadId = Optional.ofNullable((String) task.payload().get(AFTER)).map(TurnId::of);
        while (aheadId.isPresent()) {
            Optional<TaskRecord> ahead = queue.get(aheadId.get().value());
            if (ahead.isEmpty()) {
                // Forgotten, so it has ended; one that never ran held only its place in the line.
                if (!neverRan(aheadId.get(), lastBegun)) {
                    return Optional.empty();
                }
                aheadId = order.before(sessionId, aheadId.get());
            } else if (cancelledInLine(ahead.get())) {
                aheadId = Optional.ofNullable((String) ahead.get().payload().get(AFTER)).map(TurnId::of);
            } else {
                return ahead.filter(previous -> !previous.status().terminal())
                        .or(() -> queue.get(TurnCloseWorker.taskId(ahead.get().id()))
                                .filter(closing -> !closing.status().terminal()))
                        .map(TaskRecord::id);
            }
        }
        return Optional.empty();
    }

    /**
     * The turns of the session's line that have not ended, oldest first: the one underway, or whose way
     * is free, then those that stand behind it. Read from the end of the line back to the first turn
     * that ended after it ran; a turn cancelled while it stood in line is passed over, whether its task
     * is still there or already forgotten.
     */
    List<Turn> unfinishedTurns(SessionId sessionId) {
        List<Turn> unfinished = new ArrayList<>();
        Optional<TurnId> lastBegun = order.lastBegun(sessionId);
        boolean pastBegun = false;
        Optional<TurnId> next = order.last(sessionId);
        while (next.isPresent()) {
            TurnId turnId = next.get();
            Optional<Turn> turn = turn(turnId);
            if (turn.isEmpty()) {
                if (pastBegun || !neverRan(turnId, lastBegun)) {
                    break;
                }
                next = order.before(sessionId, turnId);
                continue;
            }
            if (turn.get().status().isFinal() && !cancelledInLine(turnId)) {
                break;
            }
            if (!turn.get().status().isFinal()) {
                unfinished.addFirst(turn.get());
            }
            pastBegun = pastBegun || lastBegun.filter(turnId::equals).isPresent();
            next = before(turnId);
        }
        return unfinished;
    }

    /** Notes in its session's line that the turn begins to run. */
    void began(Turn turn) {
        order.began(turn.sessionId(), turn.id());
    }

    /**
     * Whether a turn the queue has forgotten never ran: it stands behind the turn that began last.
     * In a line that notes no turn that began, it is taken to have run.
     */
    private static boolean neverRan(TurnId forgotten, Optional<TurnId> lastBegun) {
        return lastBegun.filter(begun -> !begun.equals(forgotten)).isPresent();
    }

    /** Whether the turn was cancelled before it ever ran — a follow-up withdrawn while it waited for its turn. */
    boolean cancelledInLine(TurnId turnId) {
        return queue.get(turnId.value()).map(TurnTaskMapper::cancelledInLine).orElse(false);
    }

    static boolean cancelledInLine(TaskRecord task) {
        return task.status() == TaskStatus.CANCELLED && !task.state().containsKey(BEGUN);
    }

    /** What a finished turn task keeps in its state. */
    static Map<String, Object> finishedState(TurnStatus status, TurnOutcome outcome) {
        Map<String, Object> outcomeJson = new LinkedHashMap<>();
        outcomeJson.put("status", outcome.status().name());
        outcomeJson.put("incompleteReason", outcome.incompleteReason().map(Enum::name).orElse(null));
        Map<String, Object> usageJson = new LinkedHashMap<>();
        usageJson.put("inputTokens", outcome.usage().inputTokens());
        usageJson.put("outputTokens", outcome.usage().outputTokens());
        usageJson.put("cachedInputTokens", outcome.usage().cachedInputTokens());
        usageJson.put("reasoningTokens", outcome.usage().reasoningTokens());
        outcomeJson.put("usage", usageJson);
        outcomeJson.put("rounds", outcome.rounds());
        outcomeJson.put("answer", outcome.answer().map(MESSAGES::toJson).orElse(null));
        return Map.of(BEGUN, true, STATUS, status.name(), OUTCOME, outcomeJson);
    }

    /**
     * The turn of this task and whatever it runs under, nearest first: the
     * turn that called it and the turns above that one — which is whom a
     * turn's events are also for. The turn alone where no task of it is left.
     */
    List<TurnId> withTurnsAbove(TurnId turnId) {
        return queue.get(turnId.value()).map(this::withTurnsAbove).orElse(List.of(turnId));
    }

    /** {@link #withTurnsAbove(TurnId)} for the turn of this task. */
    List<TurnId> withTurnsAbove(TaskRecord task) {
        List<TurnId> turns = new ArrayList<>();
        turns.add(TurnId.of(task.id()));
        String parentId = task.parentTaskId();
        while (parentId != null) {
            turns.add(TurnId.of(parentId));
            // The task above that one, or none at the top: a turn's events are heard on every turn above it.
            parentId = queue.get(parentId).map(TaskRecord::parentTaskId).orElse(null);
        }
        return turns;
    }

    /** The turn as its task stands right now; empty when no turn task has this id. */
    Optional<Turn> turn(TurnId turnId) {
        // A turn of another namespace does not exist for whoever asks from here, however it came by the id.
        return queue.get(turnId.value())
                .filter(task -> TYPE.equals(task.type()))
                .filter(task -> scope.namespace().value().equals(task.payload().get(CallerBoundWorker.NAMESPACE)))
                .map(this::turn);
    }

    /**
     * The agent the turn runs, as its task keeps it; empty when no turn task has this id. Reads
     * nothing else of the turn — not what it asks, which {@link #turn(TurnId)} reads.
     */
    Optional<AgentDefinition> agent(TurnId turnId) {
        return queue.get(turnId.value())
                .filter(task -> TYPE.equals(task.type()))
                .filter(task -> scope.namespace().value().equals(task.payload().get(CallerBoundWorker.NAMESPACE)))
                .map(task -> json.convertValue(task.payload().get(AGENT), AgentDefinition.class));
    }

    @SuppressWarnings("unchecked")
    Turn turn(TaskRecord task) {
        TurnId turnId = TurnId.of(task.id());
        SessionId sessionId = SessionId.of((String) task.payload().get(SESSION_ID));
        Asking asking = asking(task);
        return new Turn(turnId, callerOf(task), sessionId,
                json.convertValue(task.payload().get(AGENT), AgentDefinition.class),
                status(task, asking.standsStill()),
                asking.interruptions(),
                task.state().get(OUTCOME) instanceof Map<?, ?> outcome
                        ? Optional.of(outcomeFromJson((Map<String, Object>) outcome)) : Optional.empty(),
                task.status() == TaskStatus.FAILED && !task.cancelRequested()
                        ? Optional.of(failure(task)) : Optional.empty());
    }

    /** The round cap a finished turn task's answer was given at; empty when it answered before, or did not answer. */
    @SuppressWarnings("unchecked")
    static Optional<Integer> roundCap(TaskRecord task) {
        return task.state().get(OUTCOME) instanceof Map<?, ?> outcome
                ? outcomeFromJson((Map<String, Object>) outcome).roundCap() : Optional.empty();
    }

    /** What a failed turn task keeps in its state: the kind of its failure. */
    static Map<String, Object> failedState(TurnFailure.Kind kind) {
        return Map.of(BEGUN, true, FAILURE_KIND, kind.name());
    }

    /** The failure of a failed turn task: its kind as kept in its state, its message as the queue recorded it. */
    private static TurnFailure failure(TaskRecord task) {
        TurnFailure.Kind kind = Arrays.stream(TurnFailure.Kind.values())
                .filter(known -> known.name().equals(task.state().get(FAILURE_KIND)))
                .findFirst()
                .orElse(TurnFailure.Kind.OTHER);
        return new TurnFailure(kind, task.failure().message());
    }

    /** The turn that called this one as a sub-agent: the nearest turn task above it; empty for a turn of its own. */
    Optional<TurnId> callerOf(TaskRecord task) {
        // A turn a tool handed its call to hangs under that call's task.
        Optional<TaskRecord> above = Optional.ofNullable(task.parentTaskId()).flatMap(queue::get);
        while (above.isPresent() && !TYPE.equals(above.get().type())) {
            above = Optional.ofNullable(above.get().parentTaskId()).flatMap(queue::get);
        }
        return above.map(caller -> TurnId.of(caller.id()));
    }

    /** The turn of the same session this one was lined up behind; empty for the session's first. */
    Optional<TurnId> before(TurnId turnId) {
        return queue.get(turnId.value())
                .map(task -> (String) task.payload().get(AFTER))
                .map(TurnId::of);
    }

    /**
     * What a turn asks right now, and whether it stands still asking it.
     *
     * @param standsStill whether nothing of the turn works any more and something of it asks: its
     *                    own task is parked, and every call of it that has not ended is parked on a
     *                    question without an answer, or on sub-agent turns that all stand still
     */
    private record Asking(List<Interruption> interruptions, boolean standsStill) {
    }

    /**
     * What the turn has to ask right now — the questions among its messages that have no answer and
     * whose call has not ended, then those of the sub-agent turns under it — and whether it stands
     * still asking. A turn that has ended asks nothing: its calls ended with it. A question is
     * listed the moment its call asked it, also while the turn or a call beside it still works;
     * the turn stands still only once none does.
     *
     * <p>The messages are read only where a call that has not ended says it may ask
     * ({@link ToolCallWorker#ASKS}): a turn is read at every step of its calls, and most turns ask
     * nothing. The call says so before its question is written, so no question is passed over. A
     * call parked that way without an open question works: its question has its answer, and the
     * call is being woken.
     */
    private Asking asking(TaskRecord task) {
        if (task.status().terminal()) {
            return new Asking(List.of(), false);
        }
        // The turn's own task works unless it is parked: on its calls, or in its session's line.
        boolean works = task.status() != TaskStatus.SUSPENDED;
        Set<String> mayAsk = new HashSet<>();
        Set<String> parkedAsking = new HashSet<>();
        List<Interruption> below = new ArrayList<>();
        // A turn a tool handed its call to hangs under that call's task.
        for (TaskRecord call : queue.children(task.id())) {
            if (call.status().terminal()) {
                continue;
            }
            List<Asking> subAgents = queue.children(call.id()).stream()
                    .filter(child -> TYPE.equals(child.type()) && !child.status().terminal())
                    .map(this::asking).toList();
            subAgents.forEach(subAgent -> below.addAll(subAgent.interruptions()));
            if (call.status() != TaskStatus.SUSPENDED) {
                works = true;
            }
            if (ToolCallWorker.TYPE.equals(call.type()) && call.state().containsKey(ToolCallWorker.ASKS)) {
                String callId = (String) call.payload().get(ToolCallWorker.CALL_ID);
                mayAsk.add(callId);
                if (call.status() == TaskStatus.SUSPENDED) {
                    parkedAsking.add(callId);
                }
            } else if (subAgents.isEmpty() || subAgents.stream().anyMatch(subAgent -> !subAgent.standsStill())) {
                // Parked on its sub-agents: it works while one of them does, and is woken once all have ended.
                works = true;
            }
        }
        List<Interruption> interruptions = new ArrayList<>();
        if (!mayAsk.isEmpty()) {
            SessionId sessionId = SessionId.of((String) task.payload().get(SESSION_ID));
            List<StoredMessage> kept = sessionStore.getHistory(sessionId, TurnId.of(task.id()));
            Map<String, Instant> keptAt = kept.stream()
                    .collect(Collectors.toMap(stored -> stored.message().id(), StoredMessage::storedAt));
            TurnHistory.openInterruptions(sessionId, kept.stream().map(StoredMessage::message).toList()).stream()
                    .filter(open -> mayAsk.contains(open.id()))
                    .map(open -> open.withRequestedAt(keptAt.get(open.messageId())))
                    .forEach(interruptions::add);
            interruptions.forEach(open -> parkedAsking.remove(open.id()));
        }
        works = works || !parkedAsking.isEmpty();
        interruptions.addAll(below);
        return new Asking(interruptions, !works && !interruptions.isEmpty());
    }

    /**
     * Stops the calls of a turn that ends by itself while they have not ended, as a stop of the
     * turn does: the calls, and the sub-agent turns under them, are told to stop, and those left
     * without a result are closed once all have ended ({@link TurnCloseWorker}). Called before
     * the turn's task ends, since the session's next turn looks for the closing task then.
     */
    void stopCalls(TurnId turnId) {
        submitClose(turnId);
        queue.children(turnId.value()).stream()
                .filter(child -> !child.status().terminal())
                .forEach(child -> queue.cancel(child.id()));
    }

    /**
     * Puts a task on the queue for the turn, and for each sub-agent turn under it, that has not ended:
     * it closes the calls the turn ends with, once the turn has ended ({@link TurnCloseWorker}).
     */
    void submitClose(TurnId turnId) {
        unfinishedTurnTasks(turnId).forEach(task -> queue.submit(TurnCloseWorker.submission(task)));
    }

    /** The tasks of the turn and of the sub-agent turns under it that have not ended. */
    private List<TaskRecord> unfinishedTurnTasks(TurnId turnId) {
        List<TaskRecord> unfinished = new ArrayList<>();
        queue.get(turnId.value())
                .filter(task -> TYPE.equals(task.type()) && !task.status().terminal())
                .ifPresent(unfinished::add);
        // Tool calls lie between a turn and the turns below it.
        for (TaskRecord call : queue.children(turnId.value())) {
            for (TaskRecord child : queue.children(call.id())) {
                if (TYPE.equals(child.type())) {
                    unfinished.addAll(unfinishedTurnTasks(TurnId.of(child.id())));
                }
            }
        }
        return unfinished;
    }

    /**
     * The tasks of this call under the task, of its turn and of the sub-agent turns under it, ended
     * or not: a call the turn made has one from its start to its end and after, a call id nobody
     * made has none.
     */
    List<TaskRecord> calls(String taskId, String callId) {
        List<TaskRecord> calls = new ArrayList<>();
        for (TaskRecord child : queue.children(taskId)) {
            if (ToolCallWorker.TYPE.equals(child.type()) && callId.equals(child.payload().get(ToolCallWorker.CALL_ID))) {
                calls.add(child);
            }
            calls.addAll(calls(child.id(), callId));
        }
        return calls;
    }

    /**
     * A turn reads as interrupted once it stands still with something to ask; while anything of it
     * works it runs or waits, whatever its calls ask already.
     */
    private static TurnStatus status(TaskRecord task, boolean standsStill) {
        return switch (task.status()) {
            // A turn that was woken waits in the queue for a worker; it has long started.
            case QUEUED -> task.startedAt() == null && task.attempt() == 0 ? TurnStatus.QUEUED : TurnStatus.RUNNING;
            case RUNNING -> TurnStatus.RUNNING;
            // Parked before it began: it stands in its session's line.
            case SUSPENDED -> !task.state().containsKey(BEGUN) ? TurnStatus.QUEUED
                    : standsStill ? TurnStatus.INTERRUPTED : TurnStatus.WAITING;
            case COMPLETED -> TurnStatus.valueOf((String) task.state().get(STATUS));
            case CANCELLED -> TurnStatus.CANCELLED;
            // A cancel closes the connection under a running model call; what
            // fails then is the cancel arriving, not the turn.
            case FAILED -> task.cancelRequested() ? TurnStatus.CANCELLED : TurnStatus.FAILED;
        };
    }

    /** A stored {@code WAITING_FOR_TOOLS} reads as waiting, as the name {@code WAITING} does that once stood for an answer too. */
    private static TurnOutcome.Status outcomeStatus(String stored) {
        return "WAITING_FOR_TOOLS".equals(stored) ? TurnOutcome.Status.WAITING : TurnOutcome.Status.valueOf(stored);
    }

    @SuppressWarnings("unchecked")
    private static TurnOutcome outcomeFromJson(Map<String, Object> json) {
        Map<String, Object> usage = (Map<String, Object>) json.get("usage");
        return new TurnOutcome(
                outcomeStatus((String) json.get("status")),
                Optional.ofNullable((String) json.get("incompleteReason")).map(TurnOutcome.IncompleteReason::valueOf),
                new Usage(tokens(usage, "inputTokens"), tokens(usage, "outputTokens"),
                        tokens(usage, "cachedInputTokens"), tokens(usage, "reasoningTokens")),
                ((Number) json.get("rounds")).intValue(), Set.of(), List.of(), answerFromJson(json));
    }

    private static long tokens(Map<String, Object> usage, String key) {
        return ((Number) usage.get(key)).longValue();
    }

    /** A record with only a {@code text} reads back as an assistant message without id. */
    @SuppressWarnings("unchecked")
    private static Optional<TurnMessage> answerFromJson(Map<String, Object> json) {
        if (json.get("answer") instanceof Map<?, ?> answer) {
            return Optional.of(MESSAGES.fromJson((Map<String, Object>) answer));
        }
        return json.get("text") instanceof String text && "COMPLETED".equals(json.get("status"))
                ? Optional.of(TurnMessage.assistant(text)) : Optional.empty();
    }
}
