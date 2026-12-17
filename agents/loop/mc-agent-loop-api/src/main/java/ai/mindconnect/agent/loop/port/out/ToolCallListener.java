package ai.mindconnect.agent.loop.port.out;

import java.time.Duration;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;

/**
 * Hears what becomes of a tool call from whoever runs it or ends it, and keeps it among the
 * messages of the call's turn: what the call asks is a {@link TurnMessage.Type#INTERRUPTION}
 * there, what it ends with its {@link TurnMessage.Type#TOOL_RESULT}. The messages are all that is
 * kept of a call — whoever runs it reads them first ({@code TurnHistory.stateOf}).
 *
 * <p>Told synchronously, before whoever tells goes on: a call that asked is left alone until it
 * is answered, one that ended is over, and both are read back from what was kept. So a listener
 * whose store fails throws, and that fails the execution that told it.
 */
public interface ToolCallListener {

    /**
     * The call cannot go on by itself and asks somebody outside.
     *
     * @param turnId    the turn that made the call
     * @param sessionId the session of that turn
     */
    void onAsked(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Interrupted question);

    /**
     * The call is over.
     *
     * @param turnId    the turn that made the call
     * @param sessionId the session of that turn
     * @param output    the call's result, also where it is a refusal, what somebody answered or why
     *                  the call was closed
     * @param ran       how long the call ran ({@link TurnMessage#withDuration}); empty for a call that
     *                  never began to run or ended while it waited for an answer
     */
    void onEnded(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Completed output, Optional<Duration> ran);
}
