package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.AgentRound;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentRoundAdvisor;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * {@link AgentLoop} as ordinary code: turns {@link AgentRound} round after
 * round until the model has answered or something is missing.
 *
 * <p>Everything that happens BETWEEN two rounds happens here, and only here:
 * persist, report, check the cancel, let the user steer, count the rounds
 * up to the round cap. The round knows nothing of it — which limits the round to its
 * actual topic: what to do in this one revolution.
 *
 * <p>One instance serves every turn. What it remembers of a turn lasts as
 * long as one call: which requests are underway here, and which of those
 * were told to stop.
 */
public final class DefaultAgentLoop implements AgentLoop {

    private static final Logger log = LoggerFactory.getLogger(DefaultAgentLoop.class);

    /** What the model reads for a call an earlier turn left without a result. */
    static final String NO_RESULT = "Error: this call has no result — the turn that made it ended before the "
            + "tool answered, so it may not have run.";

    private final AgentRound round;
    private final int maxRounds;
    /** The requests a call of this loop is working on right now. */
    private final Set<TurnId> running = ConcurrentHashMap.newKeySet();
    /** Those of them told to stop — set from any thread, read by the one that runs the turn. */
    private final Set<TurnId> cancelled = ConcurrentHashMap.newKeySet();

    /**
     * @param maxRounds the model calls a turn may make with tools: the call
     *                  after that many may call none and its answer ends the
     *                  turn, completed at the round cap; should the model call
     *                  tools all the same, they get an error result each and
     *                  the turn ends INCOMPLETE:MAX_ROUNDS
     */
    public DefaultAgentLoop(AgentRound round, int maxRounds) {
        this.round = round;
        this.maxRounds = maxRounds;
    }

    @Override
    public TurnOutcome start(TurnContext turn, TurnMessage userMessage) {
        TurnContext watched = withGuardedListener(turn);
        List<TurnMessage> history = new ArrayList<>(turn.journal().load());
        // A repeated start finds its own question in the conversation and
        // must not ask it twice.
        boolean asked = history.stream().anyMatch(message ->
                message.type() == TurnMessage.Type.USER && turn.turnId().equals(message.turnId()));
        if (!asked) {
            ask(watched, history, userMessage);
        }
        return turnToItsEnd(watched, history);
    }

    /**
     * Appends the question, after a failed result for every call an earlier
     * turn left open: once a turn begins, every turn before it has ended, so
     * no one answers those calls any more, and no provider accepts a history
     * with a call that has no result. One append, so a repeated start finds
     * both or neither; each result belongs to the turn of its call and comes
     * before the question, so a cut at a turn boundary keeps the pair
     * together. Nothing is reported of them: they are no event of this turn.
     */
    private static void ask(TurnContext turn, List<TurnMessage> history, TurnMessage userMessage) {
        List<TurnMessage> opening = new ArrayList<>(TurnHistory.failedResultsForOpenToolCalls(history, NO_RESULT));
        opening.add(userMessage.inTurn(turn.turnId()));
        List<TurnMessage> persisted = turn.journal().append(opening);
        history.addAll(persisted);
        turn.events().onEvent(new TurnStreamEvent.MessageWritten(persisted.getLast()));
    }

    @Override
    public TurnOutcome resume(TurnContext turn, List<InterruptionAnswer> answers) {
        for (InterruptionAnswer given : answers) {
            round.answer(given);
        }
        TurnContext watched = withGuardedListener(turn);
        return turnToItsEnd(watched, new ArrayList<>(turn.journal().load()));
    }

    @Override
    public void cancel(TurnId turnId) {
        if (!running.contains(turnId)) {
            return;
        }
        // Flag first: the round that comes back from its aborted call must
        // already find the turn cancelled.
        cancelled.add(turnId);
        round.cancel(turnId);
    }

    /**
     * A watcher that throws loses its event, never the turn — also for the
     * events the model call reports through the same listener.
     */
    private static TurnContext withGuardedListener(TurnContext turn) {
        TurnEventListener turnEventListener = turn.events();
        TurnEventListener guarded = event -> {
            try {
                turnEventListener.onEvent(event);
            } catch (RuntimeException e) {
                log.warn("Turn event listener failed on {}: {}", event.getClass().getSimpleName(), e.toString());
            }
        };
        return new TurnContext(turn.turnId(), turn.sessionId(), turn.journal(), guarded,
                turn.steering(), turn.advisors());
    }

    /** Runs the rounds as the request underway here and reports how the turn left. */
    private TurnOutcome turnToItsEnd(TurnContext turn, List<TurnMessage> history) {
        TurnId turnId = turn.turnId();
        // A cancel that raced the end of an earlier call of this request is not this call's.
        cancelled.remove(turnId);
        running.add(turnId);
        TurnOutcome outcome = null;
        try {
            outcome = turnRounds(turn, history);
        } finally {
            running.remove(turnId);
            cancelled.remove(turnId);
            if (outcome == null || !outcome.waits()) {
                round.turnEnded(turnId);
            }
        }
        if (!outcome.waits()) {
            turn.events().onEvent(TurnStreamEvent.TurnUsage.of(outcome.usage()));
        }
        return outcome;
    }

    private TurnOutcome turnRounds(TurnContext turn, List<TurnMessage> history) {
        TurnId turnId = turn.turnId();
        SessionId sessionId = turn.sessionId();
        List<AgentRoundAdvisor> advisors = turn.advisors();

        // Where the turn stands is the journal's knowledge, not a caller's.
        TurnProgress soFar = turn.journal().progress();
        Usage total = soFar.usage();
        int modelRounds = soFar.modelRounds();

        while (true) {
            if (isCancelled(turn)) {
                log.debug("turn {} cancelled after {} model round(s)", turnId, modelRounds);
                return TurnOutcome.cancelled(total, modelRounds);
            }
            // The model is asked next: the one moment before a model call at
            // which a user message fits. With a call still open it would
            // split the call from its result.
            if (TurnHistory.allToolCallDone(TurnHistory.currentTurn(history))) {
                appendSteering(turn, history);
            }

            // The round cap ends the work, not the turn: the model call after the last allowed
            // one may call no tool, and what it answers is the turn's answer.
            boolean closing = modelRounds >= maxRounds && TurnHistory.allToolCallDone(TurnHistory.currentTurn(history));
            ToolChoice toolChoice = closing ? ToolChoice.NONE : ToolChoice.AUTO;
            AgentRoundAdvisor.RoundContext context = new AgentRoundAdvisor.RoundContext(
                    turnId, sessionId, List.copyOf(history));
            // Advisors wrap the round, the first one outermost.
            AgentRoundAdvisor.Execution execution =
                    () -> round.execute(turnId, sessionId, history, turn.events(), toolChoice);
            for (int i = advisors.size() - 1; i >= 0; i--) {
                AgentRoundAdvisor advisor = advisors.get(i);
                AgentRoundAdvisor.Execution inner = execution;
                execution = () -> advisor.aroundRound(context, inner);
            }
            RoundOutcome outcome = execution.proceed();
            total = total.plus(outcome.usage());

            List<TurnMessage> persisted = record(turn, history, closing ? atRoundCap(costed(outcome)) : costed(outcome));
            for (AgentRoundAdvisor advisor : advisors) {
                try {
                    advisor.afterRoundPersisted(context, persisted);
                } catch (RuntimeException e) {
                    log.warn("After-round advisor failed: {}", e.toString());
                }
            }

            // A round that came back from an aborted call says nothing about
            // the turn: what it had is persisted above, its outcome is not
            // an answer.
            if (isCancelled(turn)) {
                log.debug("turn {} cancelled during a round, after {} model round(s)", turnId, modelRounds);
                return TurnOutcome.cancelled(total, modelRounds);
            }

            switch (outcome.outcome()) {
                case ANSWERED -> {
                    modelRounds++;
                    // What the user said while the model was answering is not
                    // answered yet: the turn goes on instead of ending here.
                    if (!appendSteering(turn, history)) {
                        return TurnOutcome.completed(total, modelRounds, answerIn(persisted));
                    }
                }
                case TRUNCATED -> {
                    return TurnOutcome.incomplete(
                            TurnOutcome.IncompleteReason.MAX_OUTPUT_TOKENS, total, modelRounds + 1);
                }
                case CALLS_REQUESTED -> {
                    modelRounds++;
                    if (modelRounds > maxRounds) {
                        log.info("turn {} called tools at its round cap of {}, where it could call none", turnId,
                                maxRounds);
                        // Close the calls just asked for: a call without a result is a
                        // history no provider accepts.
                        record(turn, history, refusedResults(history, maxRounds));
                        return TurnOutcome.incomplete(
                                TurnOutcome.IncompleteReason.MAX_ROUNDS, total, modelRounds);
                    }
                }
                case TOOLS_ADVANCED -> { }
                case WAITING -> {
                    return TurnOutcome.waiting(Set.copyOf(outcome.waitingFor()),
                            round.waitingInterruptions(turnId), total, modelRounds);
                }
            }
        }
    }

    /** Told to stop here, while running — or through the journal, wherever the turn was. */
    private boolean isCancelled(TurnContext turn) {
        return cancelled.contains(turn.turnId()) || turn.journal().cancelRequested();
    }

    /**
     * What the round produced, the first message of a model round carrying
     * what that round cost — one mark per model call, set after the advisors
     * because a reviewer replaces the answer it was given.
     */
    private static List<TurnMessage> costed(RoundOutcome outcome) {
        boolean modelRound = switch (outcome.outcome()) {
            case ANSWERED, TRUNCATED, CALLS_REQUESTED -> true;
            case TOOLS_ADVANCED, WAITING -> false;
        };
        if (!modelRound || outcome.added().isEmpty()) {
            return outcome.added();
        }
        List<TurnMessage> costed = new ArrayList<>(outcome.added());
        costed.set(0, costed.get(0).withUsage(outcome.usage()));
        return costed;
    }

    /** The answers of the turn's last model call, each saying that the turn reached its round cap. */
    private List<TurnMessage> atRoundCap(List<TurnMessage> added) {
        return added.stream().map(message -> message.type() == TurnMessage.Type.ASSISTANT
                ? message.atRoundCap(maxRounds) : message).toList();
    }

    /** An error result for every call still open in the turn: the cap refused them. */
    private static List<TurnMessage> refusedResults(List<TurnMessage> history, int maxRounds) {
        return TurnHistory.failedResultsForOpenToolCalls(TurnHistory.currentTurn(history),
                "Error: not executed — this turn reached the agent's round cap of "
                        + maxRounds + " tool-call rounds (Max Iterations).");
    }

    /** Appends what the user said meanwhile; whether there was anything. */
    private boolean appendSteering(TurnContext turn, List<TurnMessage> history) {
        List<TurnMessage> said = turn.steering().drain();
        if (!said.isEmpty()) {
            log.debug("turn {} steered by {} user message(s)", turn.turnId(), said.size());
        }
        record(turn, history, said);
        return !said.isEmpty();
    }

    /**
     * Appends one step's messages as this turn's, then reports them: durable
     * first, visible after, so a watcher never sees something a reload would
     * not show.
     */
    private static List<TurnMessage> record(TurnContext turn, List<TurnMessage> history, List<TurnMessage> added) {
        if (added.isEmpty()) {
            return List.of();
        }
        List<TurnMessage> persisted = turn.journal().append(
                added.stream().map(message -> message.inTurn(turn.turnId())).toList());
        history.addAll(persisted);
        persisted.forEach(stored -> {
            toolEventsOf(stored).forEach(turn.events()::onEvent);
            turn.events().onEvent(new TurnStreamEvent.MessageWritten(stored));
        });
        return persisted;
    }

    /** The tool calls a message asks for, or the result it brings, each as an event of its own. */
    private static List<TurnStreamEvent> toolEventsOf(TurnMessage message) {
        List<TurnStreamEvent> events = new ArrayList<>();
        if (message.type() == TurnMessage.Type.TOOL_CALL) {
            List<ToolCall> calls = message.toolCalls();
            for (int i = 0; i < calls.size(); i++) {
                ToolCall call = calls.get(i);
                events.add(new TurnStreamEvent.ToolCallStarted(call.callId(), call.toolName(), call.arguments(), i));
            }
        } else if (message.type() == TurnMessage.Type.TOOL_RESULT) {
            String callId = String.valueOf(message.callId().orElse(null));
            String toolName = message.toolName().orElse("tool");
            events.add(message.failed()
                    ? new TurnStreamEvent.ToolCallFailed(callId, toolName, message.text())
                    : new TurnStreamEvent.ToolCallResult(callId, toolName, message.text()));
        }
        return events;
    }

    /**
     * The final answer as the journal returned it: stored, so it carries its
     * id, and after the advisors, so it is what a reload shows. An answered
     * round always ends with an assistant message.
     */
    private static TurnMessage answerIn(List<TurnMessage> persisted) {
        return persisted.stream()
                .filter(m -> m.type() == TurnMessage.Type.ASSISTANT)
                .reduce((first, second) -> second)
                .orElseThrow(() -> new IllegalStateException("an answered round stored no assistant message"));
    }
}
