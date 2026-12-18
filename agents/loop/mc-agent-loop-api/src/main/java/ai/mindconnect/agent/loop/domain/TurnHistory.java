package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.schema.TypeSchema;

/**
 * What the message history says about the current turn and its tool calls.
 * Nothing here is stored: the messages already say it, these functions read
 * it from them each time.
 *
 * <p>A {@link TurnMessage.Type#TOOL_CALL} without a
 * {@link TurnMessage.Type#TOOL_RESULT} of the same {@code metadata.callId} is
 * open; a {@link TurnMessage.Type#TOOL_DISPATCHED} for it means it was handed
 * to the executor. What a call asks somebody outside is a
 * {@link TurnMessage.Type#INTERRUPTION}, open until its answer is written onto
 * it ({@link #openInterruptions}); how a call stands is read from all of them
 * together ({@link #stateOf}).
 *
 * <p><b>Tool calls are read turn-locally.</b> Pass {@link #currentTurn(List)},
 * not the whole history: everything before the user message that opened the
 * current turn is a closed chapter — visible to the model as context,
 * untouchable for the executor. A dangling call from a crashed turn three
 * weeks ago must never run again just because it is technically "open"; a
 * new user message is the statement that the old turn is over. What the
 * model is sent of it is made whole by {@link #asModelReadsIt}.
 */
public final class TurnHistory {

    /**
     * Metadata key on the user message that opens a turn: the JSON schema, as maps, the turn's answer
     * has to fit. A turn that carries one is offered the {@link #ANSWER_TOOL} and gives its answer by
     * calling it.
     */
    public static final String ANSWER_SCHEMA = "answerSchema";

    /**
     * The tool a turn asked for a structured answer gives that answer with: its parameters are the
     * answer's schema, and the first call whose arguments fit it ends the turn.
     */
    public static final String ANSWER_TOOL = "structured_output";

    /**
     * Metadata key on the final message of a turn that gave a structured answer: the answer as parsed
     * JSON — the arguments of the {@link #ANSWER_TOOL} call that fit — beside the message's JSON text,
     * so the value is read from the turn's answer alone.
     */
    public static final String STRUCTURED_ANSWER = "structuredAnswer";

    /** What a model reads for a call that has no result. */
    public static final String NO_RESULT = "Error: this call has no result — the turn that made it ended before the "
            + "tool answered, so it may not have run.";

    private TurnHistory() {}

    /** The schema the current turn's answer has to fit, from the user message that opened it; empty for none. */
    @SuppressWarnings("unchecked")
    public static Optional<Map<String, Object>> answerSchema(List<TurnMessage> turn) {
        return turn.stream().filter(message -> message.type() == TurnMessage.Type.USER).findFirst()
                .map(opener -> opener.metadata().get(ANSWER_SCHEMA))
                .filter(Map.class::isInstance)
                .map(schema -> (Map<String, Object>) schema);
    }

    /**
     * The answer of a turn asked for a structured one, as a value of {@code type}: what its final
     * message carries under {@link #STRUCTURED_ANSWER}.
     *
     * @param answer the turn's final message
     * @param turnId named in the failure
     * @throws TurnFailedException of kind {@link TurnFailure.Kind#ANSWER_NOT_GIVEN} when the turn gave
     *                             no such answer
     */
    public static <T> T answer(TurnMessage answer, TurnId turnId, Class<T> type) {
        if (!answer.metadata().containsKey(STRUCTURED_ANSWER)) {
            throw new TurnFailedException(new TurnFailure(TurnFailure.Kind.ANSWER_NOT_GIVEN,
                    "Turn " + turnId + " ended without giving its answer as a " + type.getSimpleName()
                            + "; it answered: " + answer.text()), null);
        }
        return TypeSchema.of(type).valueOf(answer.metadata().get(STRUCTURED_ANSWER));
    }

    /**
     * The current turn's messages, from the user message that opened it on
     * (inclusive) — a user message the runtime inserted within the turn does
     * not start a new one. No user message yet — the whole list is the turn.
     */
    public static List<TurnMessage> currentTurn(List<TurnMessage> history) {
        List<Integer> starts = turnStarts(history);
        return starts.isEmpty() ? history : history.subList(starts.getLast(), history.size());
    }

    /**
     * Where each turn of the history begins, oldest first: the index of every
     * user message that opens one. A user message the runtime inserted within
     * a turn — one steered in, a sub-agent's report — is no start.
     */
    public static List<Integer> turnStarts(List<TurnMessage> history) {
        List<Integer> starts = new ArrayList<>();
        TurnMessage opener = null;
        for (int i = 0; i < history.size(); i++) {
            if (opensTurn(history.get(i), opener)) {
                opener = history.get(i);
                starts.add(i);
            }
        }
        return starts;
    }

    /** The calls the turn requested that are neither dispatched nor answered: they may start. */
    public static List<ToolCall> runnableToolCalls(List<TurnMessage> turn) {
        Reading reading = Reading.of(turn);
        return reading.requested().values().stream()
                .filter(call -> !reading.answered().contains(call.callId())
                        && !reading.dispatched().contains(call.callId()))
                .toList();
    }

    /** The calls the turn handed to the executor whose result is not there yet. */
    public static List<ToolCall> runningToolCalls(List<TurnMessage> turn) {
        Reading reading = Reading.of(turn);
        return reading.requested().values().stream()
                .filter(call -> !reading.answered().contains(call.callId())
                        && reading.dispatched().contains(call.callId()))
                .toList();
    }

    /**
     * Whether the call is with the executor: a dispatch marker was written for it, and it has not
     * asked since. A call that asked is handed to the executor anew once it is answered, behind a
     * marker of its own — so a call that is with the executor and of which nothing is heard is
     * under way there or lost, never one that was not handed on yet.
     */
    public static boolean handedOn(List<TurnMessage> turn, String callId) {
        boolean handedOn = false;
        for (TurnMessage message : turn) {
            if (message.callId().filter(callId::equals).isPresent()) {
                handedOn = switch (message.type()) {
                    case TOOL_DISPATCHED -> true;
                    case INTERRUPTION -> false;
                    default -> handedOn;
                };
            }
        }
        return handedOn;
    }

    /** The calls the turn requested that have no result, running or not, in the order they were requested. */
    public static List<ToolCall> openToolCalls(List<TurnMessage> turn) {
        Reading reading = Reading.of(turn);
        return reading.requested().values().stream()
                .filter(call -> !reading.answered().contains(call.callId()))
                .toList();
    }

    /** Whether every call the turn requested has its result: nothing runnable, nothing running. */
    public static boolean allToolCallDone(List<TurnMessage> turn) {
        return openToolCalls(turn).isEmpty();
    }

    /**
     * A failed result for every call in {@code messages} that has none yet,
     * running or not, in the order they were requested, each in the turn of
     * the message that requested it: what closes calls no turn will answer —
     * no provider accepts a call without its result. Closing the closed adds
     * nothing.
     */
    public static List<TurnMessage> failedResultsForOpenToolCalls(List<TurnMessage> messages, String error) {
        Set<String> closed = new HashSet<>(Reading.of(messages).answered());
        List<TurnMessage> results = new ArrayList<>();
        for (TurnMessage message : messages) {
            if (message.type() != TurnMessage.Type.TOOL_CALL) continue;
            for (ToolCall call : message.toolCalls()) {
                if (closed.add(call.callId())) {
                    results.add(TurnMessage.toolResult(call.callId(), call.toolName(), error, true)
                            .inTurn(message.turnId()));
                }
            }
        }
        return results;
    }

    /**
     * What the turn's calls ask somebody outside and have no answer to yet, in the order the model
     * made the calls. A call asks one thing at a time: the question it asked last counts, and it is
     * open until its answer is written onto it.
     *
     * @param sessionId the session of the turn, which each interruption names
     */
    public static List<Interruption> openInterruptions(SessionId sessionId, List<TurnMessage> turn) {
        Map<String, TurnMessage> asked = new LinkedHashMap<>();
        for (TurnMessage message : turn) {
            if (message.type() == TurnMessage.Type.INTERRUPTION) {
                message.callId().ifPresent(callId -> asked.put(callId, message));
            }
        }
        return Reading.of(turn).requested().values().stream()
                .filter(call -> asked.containsKey(call.callId()) && asked.get(call.callId()).interruptionAnswer().isEmpty())
                .map(call -> {
                    TurnMessage question = asked.get(call.callId());
                    return new Interruption(question.turnId(), sessionId, question.interruptionKind().orElseThrow(),
                            call, question.interruptionDetails(), question.id(), null);
                })
                .toList();
    }

    /** What the call asked last; empty for a call that never asked. */
    public static Optional<TurnMessage> lastInterruption(List<TurnMessage> turn, String callId) {
        return turn.stream()
                .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION
                        && message.callId().filter(callId::equals).isPresent())
                .reduce((earlier, later) -> later);
    }

    /** The result the call has among the turn's messages; empty while it has none. */
    public static Optional<TurnMessage> resultOf(List<TurnMessage> turn, String callId) {
        return turn.stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT
                        && message.callId().filter(callId::equals).isPresent())
                .findFirst();
    }

    /**
     * How the call stands, the one reading for whoever runs it. A call that has its result is
     * over. One whose last question has no answer waits. One whose approval was given runs; one
     * whose approval was rejected, by somebody or by the time limit, ends with the refusal as its
     * result, whatever else has been approved since. The answer to any other question is the call's
     * result. A call that asked nothing runs — unless somebody refused the same call before in the
     * turn ({@link #refusalOf}): then the refusal is its result at once.
     *
     * @param turn the messages of the call's turn, its questions among them
     */
    public static ToolCallState stateOf(List<TurnMessage> turn, ToolCall call) {
        Optional<TurnMessage> result = resultOf(turn, call.callId());
        if (result.isPresent()) {
            return new ToolCallState.Over(result.get());
        }
        Optional<TurnMessage> asked = lastInterruption(turn, call.callId());
        if (asked.isEmpty()) {
            return refusalOf(turn, call).<ToolCallState>map(TurnHistory::refused)
                    .orElseGet(() -> new ToolCallState.Runs(Optional.empty()));
        }
        Optional<InterruptionAnswer> answer = asked.get().interruptionAnswer();
        if (answer.isEmpty()) {
            return new ToolCallState.Waits(asked.get());
        }
        if (!answer.get().decidesApproval()) {
            return new ToolCallState.Ends(new ToolOutput.Completed(answer.get().text().orElse(""), false));
        }
        return answer.get().approved() ? new ToolCallState.Runs(answer) : refused(answer.get());
    }

    private static ToolCallState.Ends refused(InterruptionAnswer rejection) {
        return new ToolCallState.Ends(new ToolOutput.Completed(rejection.refusal(), true));
    }

    /**
     * The question the answer is for: what its call asked last, where that has no answer yet and
     * the answer is of its kind — an approval or a rejection for a tool approval, a reply in words
     * for any other question ({@link InterruptionAnswer#decidesApproval()}). Empty for an answer
     * nothing open asks for.
     */
    public static Optional<TurnMessage> questionFor(List<TurnMessage> turn, InterruptionAnswer answer) {
        return lastInterruption(turn, answer.interruptionId())
                .filter(open -> open.interruptionAnswer().isEmpty())
                .filter(open -> open.interruptionKind().filter(Interruption.TOOL_APPROVAL::equals).isPresent()
                        == answer.decidesApproval());
    }

    /**
     * The refusal somebody gave to the approval of the same call before in the turn — the same tool
     * with the same arguments; empty where nobody refused that call. A rejection by the approval
     * time limit is nobody's decision and no refusal: the same call asks again.
     */
    public static Optional<InterruptionAnswer> refusalOf(List<TurnMessage> turn, ToolCall call) {
        Map<String, ToolCall> requested = Reading.of(turn).requested();
        return turn.stream()
                .filter(message -> message.interruptionKind().filter(Interruption.TOOL_APPROVAL::equals).isPresent())
                .filter(question -> question.callId().map(requested::get)
                        .filter(made -> call.tool().equals(made.tool())
                                && call.canonicalArguments().equals(made.canonicalArguments()))
                        .isPresent())
                .filter(question -> !question.interruptionTimedOut())
                .flatMap(question -> question.interruptionAnswer().stream())
                .filter(answer -> !answer.approved())
                .findFirst();
    }

    /**
     * The history as a model reads it: every call directly followed by its
     * results, as no provider takes it otherwise. A result stored later —
     * after a crash, an earlier version, a later turn — moves up to its call;
     * a call without a result gets a failed one saying so; a result whose call
     * is not in the list — cut off by a memory window or a summary — is left
     * out, and so are the dispatch markers and what a call asked somebody
     * outside ({@link TurnMessage.Type#INTERRUPTION}): whoever sends a history
     * to a model, counts or summarises it for one, reads it through here. A history
     * that is whole and holds neither comes back
     * as it was. Nothing is stored: the model is asked only once the running
     * turn's calls have their results, so every call it finds open belongs to
     * a turn no one will answer any more.
     */
    public static List<TurnMessage> asModelReadsIt(List<TurnMessage> history) {
        Map<String, TurnMessage> results = new LinkedHashMap<>();
        for (TurnMessage message : history) {
            if (message.type() == TurnMessage.Type.TOOL_RESULT) {
                message.callId().ifPresent(callId -> results.putIfAbsent(callId, message));
            }
        }
        List<TurnMessage> read = new ArrayList<>(history.size());
        for (TurnMessage message : history) {
            switch (message.type()) {
                case TOOL_RESULT, TOOL_DISPATCHED, INTERRUPTION -> { }
                case TOOL_CALL -> {
                    read.add(message);
                    read.addAll(resultsOf(message, results));
                }
                default -> read.add(message);
            }
        }
        return read;
    }

    /**
     * The results of the message's calls, in the order they were stored, then one for each call that has none.
     * What is taken is taken from {@code results}: a result answers one call.
     */
    private static List<TurnMessage> resultsOf(TurnMessage callMessage, Map<String, TurnMessage> results) {
        Map<String, ToolCall> calls = new LinkedHashMap<>();
        callMessage.toolCalls().forEach(call -> calls.putIfAbsent(call.callId(), call));
        List<TurnMessage> answers = new ArrayList<>();
        for (Iterator<Map.Entry<String, TurnMessage>> it = results.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, TurnMessage> result = it.next();
            if (calls.remove(result.getKey()) != null) {
                answers.add(result.getValue());
                it.remove();
            }
        }
        calls.values().forEach(call -> answers.add(
                TurnMessage.toolResult(call.callId(), call.toolName(), NO_RESULT, true).inTurn(callMessage.turnId())));
        return answers;
    }

    /**
     * A user message opens a turn — unless it carries the id of the turn
     * already open, then it continues that one. A message without a turn id
     * always opens.
     */
    private static boolean opensTurn(TurnMessage message, TurnMessage currentOpener) {
        if (message.type() != TurnMessage.Type.USER) return false;
        if (currentOpener == null || message.turnId() == null || currentOpener.turnId() == null) return true;
        return !message.turnId().equals(currentOpener.turnId());
    }

    /** The calls a turn requested, in order, and the ids of those dispatched and answered. */
    private record Reading(Map<String, ToolCall> requested, Set<String> dispatched, Set<String> answered) {

        static Reading of(List<TurnMessage> turn) {
            Map<String, ToolCall> requested = new LinkedHashMap<>();
            Set<String> dispatched = new HashSet<>();
            Set<String> answered = new HashSet<>();
            for (TurnMessage message : turn) {
                switch (message.type()) {
                    case TOOL_CALL -> message.toolCalls().forEach(c -> requested.putIfAbsent(c.callId(), c));
                    case TOOL_RESULT -> message.callId().ifPresent(answered::add);
                    case TOOL_DISPATCHED -> message.callId().ifPresent(dispatched::add);
                    default -> { }
                }
            }
            return new Reading(requested, dispatched, answered);
        }

    }
}
