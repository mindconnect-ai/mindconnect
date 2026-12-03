package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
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
 * model settings it was accepted with. How it stands is the task itself:
 * its status, the interruptions in its state, the outcome it ended with.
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

    /** State: what the turn decided about its calls, kept across parking. */
    static final String DECISIONS = "callDecisions";
    /** State of a finished turn task: how its turn ended. */
    static final String STATUS = "turnStatus";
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

    /**
     * @param order the sessions' lines of turns, which say where a turn whose task is forgotten stood
     * @param json  the runtime's mapper, which the session stores write the agent with too
     */
    TurnTaskMapper(TaskQueue queue, ScopeSupplier scope, SessionTurnOrder order, ObjectMapper json) {
        this.queue = queue;
        this.scope = scope;
        this.order = order;
        this.json = json;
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

    private static boolean cancelledInLine(TaskRecord task) {
        return task.status() == TaskStatus.CANCELLED && task.state().isEmpty();
    }

    /** What a finished turn task keeps in its state, next to what it decided about its calls. */
    static Map<String, Object> finishedState(TurnStatus status, TurnOutcome outcome) {
        Map<String, Object> outcomeJson = new LinkedHashMap<>();
        outcomeJson.put("status", outcome.status().name());
        outcomeJson.put("incompleteReason", outcome.incompleteReason().map(Enum::name).orElse(null));
        outcomeJson.put("inputTokens", outcome.usage().inputTokens());
        outcomeJson.put("outputTokens", outcome.usage().outputTokens());
        outcomeJson.put("rounds", outcome.rounds());
        outcomeJson.put("answer", outcome.answer().map(MESSAGES::toJson).orElse(null));
        return Map.of(STATUS, status.name(), OUTCOME, outcomeJson);
    }

    /** The task above this one, or {@code null} at the top: events of a turn are heard on every turn above it. */
    String parentOf(String taskId) {
        return queue.get(taskId).map(TaskRecord::parentTaskId).orElse(null);
    }

    /**
     * The turn of this task and whatever it runs under, nearest first: the
     * turn that called it and the turns above that one — which is whom a
     * turn's events are also for.
     */
    List<TurnId> withTurnsAbove(TaskRecord task) {
        List<TurnId> turns = new ArrayList<>();
        turns.add(TurnId.of(task.id()));
        String parentId = task.parentTaskId();
        while (parentId != null) {
            turns.add(TurnId.of(parentId));
            parentId = parentOf(parentId);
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

    @SuppressWarnings("unchecked")
    Turn turn(TaskRecord task) {
        TurnId turnId = TurnId.of(task.id());
        SessionId sessionId = SessionId.of((String) task.payload().get(SESSION_ID));
        List<Interruption> interruptions = interruptions(task);
        return new Turn(turnId, Optional.ofNullable(callerOf(task)), sessionId,
                json.convertValue(task.payload().get(AGENT), AgentDefinition.class),
                status(task, interruptions),
                interruptions,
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

    /** What a failed turn task keeps in its state beside the rest: the kind of its failure. */
    static Map<String, Object> failedState(Map<String, Object> state, TurnFailure.Kind kind) {
        Map<String, Object> failed = new LinkedHashMap<>(state);
        failed.put(FAILURE_KIND, kind.name());
        return failed;
    }

    /** The failure of a failed turn task: its kind as kept in its state, its message as the queue recorded it. */
    private static TurnFailure failure(TaskRecord task) {
        TurnFailure.Kind kind = Arrays.stream(TurnFailure.Kind.values())
                .filter(known -> known.name().equals(task.state().get(FAILURE_KIND)))
                .findFirst()
                .orElse(TurnFailure.Kind.OTHER);
        return new TurnFailure(kind, task.failure().message());
    }

    /** The turn that called this one as a sub-agent, or {@code null}: the nearest turn task above it. */
    private TurnId callerOf(TaskRecord task) {
        // A turn a tool handed its call to hangs under that call's task.
        Optional<TaskRecord> above = Optional.ofNullable(task.parentTaskId()).flatMap(queue::get);
        while (above.isPresent() && !TYPE.equals(above.get().type())) {
            above = Optional.ofNullable(above.get().parentTaskId()).flatMap(queue::get);
        }
        return above.map(caller -> TurnId.of(caller.id())).orElse(null);
    }

    /** The turn of the same session this one was lined up behind; empty for the session's first. */
    Optional<TurnId> before(TurnId turnId) {
        return queue.get(turnId.value())
                .map(task -> (String) task.payload().get(AFTER))
                .map(TurnId::of);
    }

    /**
     * What the turn has to ask right now: its own open interruptions and
     * those of the sub-agent turns under it. Read from the tasks at this
     * moment — a turn that has been answered and woken is no longer parked,
     * and what it asked is no longer open, whatever its state still lists.
     */
    private List<Interruption> interruptions(TaskRecord task) {
        List<Interruption> interruptions = new ArrayList<>();
        if (task.status() == TaskStatus.SUSPENDED) {
            interruptions.addAll(CallDecisionLog.fromState(task.state().get(DECISIONS)).interruptions(
                    TurnId.of(task.id()), SessionId.of((String) task.payload().get(SESSION_ID))));
        }
        // A turn a tool handed its call to hangs under that call's task, so
        // the way down leads through tasks that are no turns.
        interruptions.addAll(below(task));
        return interruptions;
    }

    /**
     * Puts a task on the queue for the turn, and for each sub-agent turn under it, that has not ended:
     * it closes the calls the turn is stopped with, once the turn has ended ({@link TurnCloseWorker}).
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
     * Whether the turn, or a sub-agent turn under it, ever made this call — a call that asked
     * and has its answer by now is one, a call id nobody made is not.
     */
    boolean hasCall(TurnId turnId, String callId) {
        return hasCall(turnId.value(), callId);
    }

    private boolean hasCall(String taskId, String callId) {
        for (TaskRecord child : queue.children(taskId)) {
            if (ToolCallWorker.TYPE.equals(child.type()) && callId.equals(child.payload().get(ToolCallWorker.CALL_ID))
                    || hasCall(child.id(), callId)) {
                return true;
            }
        }
        return false;
    }

    private List<Interruption> below(TaskRecord task) {
        List<Interruption> interruptions = new ArrayList<>();
        for (TaskRecord child : queue.children(task.id())) {
            if (!child.status().terminal()) {
                interruptions.addAll(TYPE.equals(child.type()) ? interruptions(child) : below(child));
            }
        }
        return interruptions;
    }

    private static TurnStatus status(TaskRecord task, List<Interruption> interruptions) {
        return switch (task.status()) {
            // A turn that was woken waits in the queue for a worker; it has long started.
            case QUEUED -> task.startedAt() == null && task.attempt() == 0 ? TurnStatus.QUEUED : TurnStatus.RUNNING;
            case RUNNING -> TurnStatus.RUNNING;
            // Parked before it ever ran: it stands in its session's line.
            case SUSPENDED -> task.state().isEmpty() ? TurnStatus.QUEUED
                    : interruptions.isEmpty() ? TurnStatus.WAITING : TurnStatus.INTERRUPTED;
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

    private static TurnOutcome outcomeFromJson(Map<String, Object> json) {
        return new TurnOutcome(
                outcomeStatus((String) json.get("status")),
                Optional.ofNullable((String) json.get("incompleteReason")).map(TurnOutcome.IncompleteReason::valueOf),
                Usage.of(((Number) json.get("inputTokens")).longValue(), ((Number) json.get("outputTokens")).longValue()),
                ((Number) json.get("rounds")).intValue(), Set.of(), List.of(), answerFromJson(json));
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
