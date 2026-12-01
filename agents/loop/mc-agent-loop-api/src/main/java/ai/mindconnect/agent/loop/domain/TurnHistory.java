package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the message history says about the current turn and its tool calls.
 * Nothing here is stored: the messages already say it, these functions read
 * it from them each time.
 *
 * <p>A {@link TurnMessage.Type#TOOL_CALL} without a
 * {@link TurnMessage.Type#TOOL_RESULT} of the same {@code metadata.callId} is
 * open; a {@link TurnMessage.Type#TOOL_DISPATCHED} for it means it is already
 * running. A call that waits for approval reads as running.
 *
 * <p><b>Tool calls are read turn-locally.</b> Pass {@link #currentTurn(List)},
 * not the whole history: everything before the user message that opened the
 * current turn is a closed chapter — visible to the model as context,
 * untouchable for the executor. A dangling call from a crashed turn three
 * weeks ago must never run again just because it is technically "open"; a
 * new user message is the statement that the old turn is over.
 */
public final class TurnHistory {

    private TurnHistory() {}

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

    /** The calls the turn dispatched whose result is not there yet. */
    public static List<ToolCall> runningToolCalls(List<TurnMessage> turn) {
        Reading reading = Reading.of(turn);
        return reading.requested().values().stream()
                .filter(call -> !reading.answered().contains(call.callId())
                        && reading.dispatched().contains(call.callId()))
                .toList();
    }

    /** Whether every call the turn requested has its result: nothing runnable, nothing running. */
    public static boolean allToolCallDone(List<TurnMessage> turn) {
        return runnableToolCalls(turn).isEmpty() && runningToolCalls(turn).isEmpty();
    }

    /**
     * A failed result for every call of the turn that has none yet, running
     * or not, in the order they were requested: what closes a turn that ends
     * with calls open — no provider accepts a call without its result.
     */
    public static List<TurnMessage> failedResultsForOpenToolCalls(List<TurnMessage> turn, String error) {
        Reading reading = Reading.of(turn);
        return reading.requested().values().stream()
                .filter(call -> !reading.answered().contains(call.callId()))
                .map(call -> TurnMessage.toolResult(call.callId(), call.toolName(), error, true))
                .toList();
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
