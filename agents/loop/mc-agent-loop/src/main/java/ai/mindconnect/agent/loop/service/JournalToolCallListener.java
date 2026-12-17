package ai.mindconnect.agent.loop.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

/**
 * Keeps what becomes of a call in the journal of its turn: the question it asks and its result
 * are messages there, each written the moment the call tells it. A journal that fails is the
 * caller's failure.
 */
public final class JournalToolCallListener implements ToolCallListener {

    private final TurnJournal journal;

    /** @param journal the journal of the turn whose calls are told here */
    public JournalToolCallListener(TurnJournal journal) {
        this.journal = journal;
    }

    @Override
    public void onAsked(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Interrupted question) {
        journal.append(List.of(TurnMessage.interruption(call.callId(), call.toolName(), question.kind(),
                question.details()).inTurn(turnId)));
    }

    @Override
    public void onEnded(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Completed output,
                        Optional<Duration> ran) {
        TurnMessage result = TurnMessage.toolResult(call.callId(), call.toolName(), output.text(), output.failed());
        journal.append(List.of(ran.map(result::withDuration).orElse(result).inTurn(turnId)));
    }
}
