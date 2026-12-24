package ai.mindconnect.agent.session.view;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.view.TurnEventView.InterruptionResolved.Resolution;

/**
 * An event or a piece of a session's stream as the view a client shows of one turn — one view, or
 * none for what a client is not shown. Nothing is remembered between two of them: each says itself
 * which turn it is from.
 *
 * <p>A client shows the turns a turn starts as a tree, so what a sub-agent does is wrapped as an
 * event of that sub-agent, under the task it runs as. Every sub-agent is shown one level below the
 * turn, however deep it is nested.
 */
public final class TurnEventViewMapper {

    private final TurnId turnId;

    /** @param turnId the turn that is shown; every other turn's events are a sub-agent's */
    public TurnEventViewMapper(TurnId turnId) {
        this.turnId = turnId;
    }

    public Optional<TurnEventView> view(TurnEvent event) {
        boolean own = event.turnId().filter(turnId::equals).isPresent();
        String task = event.turnId().map(TurnEventViewMapper::taskId).orElse(null);
        return switch (event.event()) {
            case TurnStreamEvent.AskingLlm asking -> shown(own, task, new TurnEventView.AskingLlm());
            case TurnStreamEvent.ToolCallStarted call -> shown(own, task,
                    new TurnEventView.ToolCallStarted(call.callId(), call.toolName(), call.arguments()));
            case TurnStreamEvent.ToolCallResult result -> shown(own, task, new TurnEventView.ToolCallResult(
                    result.callId(), result.toolName(), result.result(), result.duration()));
            case TurnStreamEvent.ToolCallFailed failed -> shown(own, task, new TurnEventView.ToolCallFailed(
                    failed.callId(), failed.toolName(), failed.error(), failed.duration()));
            // Whoever asks, the question is the turn's: it stands with the turn.
            case TurnStreamEvent.MessageWritten written -> interruption(written.message(), event.sessionId());
            case TurnStreamEvent.TurnUsage usage -> own
                    ? Optional.of(new TurnEventView.TurnUsage(usage.inputTokens(), usage.outputTokens()))
                    : Optional.empty();
            case SessionStreamEvent.Done done -> own ? Optional.of(new TurnEventView.Done(done.status(), done.text(),
                    done.incompleteReason(), done.roundCap())) : Optional.empty();
            // A turn that broke off ends the turn too: a client that only watches the session learns it here.
            case SessionStreamEvent.Failed failed -> own
                    ? Optional.of(new TurnEventView.Failed(failed.message())) : Optional.empty();
            case SessionStreamEvent.Cancelled cancelled -> own
                    ? Optional.of(new TurnEventView.Cancelled()) : Optional.empty();
            case SessionStreamEvent.Steered steered -> own
                    ? Optional.of(new TurnEventView.Steered(steered.messageId(), steered.text())) : Optional.empty();
            case SessionStreamEvent.SubAgentStarted started -> own ? Optional.empty()
                    : Optional.of(new TurnEventView.SubAgentStarted(task, started.agentName(), event.sessionId()));
            case SessionStreamEvent.SubAgentDone ended -> own ? Optional.empty()
                    : Optional.of(new TurnEventView.SubAgentDone(task, ended.agentName(), event.sessionId(),
                            ended.status(), ended.text(), ended.error()));
            case SessionStreamEvent.Other told -> shown(own, task,
                    new TurnEventView.PluginEvent(told.kind(), told.toDetails()));
            // The rest — the events that tell of a question beside its message — is nothing a client shows.
            default -> Optional.empty();
        };
    }

    /** A piece the model writes, as the text or the thinking a client appends to what it shows. */
    public TurnEventView view(TurnDelta delta) {
        TurnEventView view = switch (delta.kind()) {
            case TEXT -> new TurnEventView.TextDelta(delta.text());
            case THINKING -> new TurnEventView.Thinking(delta.text());
        };
        return delta.turnId().equals(turnId) ? view : new TurnEventView.SubAgentEvent(taskId(delta.turnId()), view);
    }

    /**
     * A question as its message says it: told when the call asks, and again once it has its answer —
     * somebody's or the time limit's. The one telling every kind of question has; no other message is shown.
     */
    private static Optional<TurnEventView> interruption(TurnMessage message, SessionId session) {
        Optional<String> kind = message.interruptionKind();
        Optional<String> id = message.callId();
        if (kind.isEmpty() || id.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(message.interruptionAnswer()
                .<TurnEventView>map(answer -> new TurnEventView.InterruptionResolved(id.get(), kind.get(),
                        resolution(answer, message.interruptionTimedOut())))
                .orElseGet(() -> new TurnEventView.InterruptionRequested(new Interruption(message.turnId(), session,
                        kind.get(), message.interruptionCall().orElseThrow(),
                        message.interruptionDetails(), message.id(), null))));
    }

    private static Resolution resolution(InterruptionAnswer answer, boolean timedOut) {
        if (timedOut) {
            return Resolution.TIMED_OUT;
        }
        if (!answer.decidesApproval()) {
            return Resolution.ANSWERED;
        }
        return answer.approved() ? Resolution.APPROVED : Resolution.REJECTED;
    }

    private static Optional<TurnEventView> shown(boolean own, String task, TurnEventView view) {
        return Optional.of(own ? view : new TurnEventView.SubAgentEvent(task, view));
    }

    /** The task a sub-agent's turn is shown as: the same for every event of that turn. */
    private static String taskId(TurnId turnId) {
        return UUID.nameUUIDFromBytes(turnId.value().getBytes(StandardCharsets.UTF_8)).toString();
    }
}
