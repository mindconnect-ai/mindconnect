package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventTranslator;

/**
 * Keeps what becomes of a call in the session of its turn, as the loop's listener keeps it in a
 * journal: the question it asks and its result are messages there. Each is stored first and told
 * after, as the turn's worker tells what the turn writes, so nobody hears of a message a reload
 * would not show. Told by the task that runs the call ({@link ToolCallWorker}) and by the task
 * that closes the calls a turn ended with ({@link TurnCloseWorker}).
 */
final class StoredToolCallListener implements ToolCallListener {

    private static final Logger log = LoggerFactory.getLogger(StoredToolCallListener.class);

    private final SessionStore sessionStore;
    private final TurnStream turnStream;
    private final TurnTaskMapper turnTaskMapper;

    StoredToolCallListener(SessionStore sessionStore, TurnStream turnStream, TurnTaskMapper turnTaskMapper) {
        this.sessionStore = sessionStore;
        this.turnStream = turnStream;
        this.turnTaskMapper = turnTaskMapper;
    }

    /** The question is a message of the session, then told as the request it is. */
    @Override
    public void asked(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Interrupted question) {
        write(turnId, sessionId, TurnMessage.interruption(call.callId(), call.toolName(), question.kind(), question.details()),
                (translator, stored) -> translator.interrupted(new Interruption(turnId, sessionId, question.kind(),
                        call, question.details(), stored.id())));
    }

    /** The result is a message of the session, with how long the call ran. */
    @Override
    public void ended(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput.Completed output,
                      Optional<Duration> ran) {
        TurnMessage result = TurnMessage.toolResult(call.callId(), call.toolName(), output.text(), output.failed());
        write(turnId, sessionId, ran.map(result::withDuration).orElse(result), (translator, stored) -> { });
    }

    /**
     * Appends the message as the turn's and tells it, a tool's result as its event first. A store
     * that fails is the caller's failure; a listener that fails loses its event and nothing else.
     */
    private void write(TurnId turnId, SessionId sessionId, TurnMessage message,
                       BiConsumer<SessionEventTranslator, TurnMessage> then) {
        Session session = sessionStore.find(sessionId).orElseThrow();
        Turn turn = turnTaskMapper.turn(turnId).orElseThrow();
        TurnMessage stored = sessionStore.append(session.id(), List.of(message.inTurn(turn.id()))).getFirst();
        try {
            SessionEventTranslator translator = turnStream.of(session, turn);
            TurnStreamEvent.toolEventsOf(stored).forEach(translator::report);
            translator.report(new TurnStreamEvent.MessageWritten(stored));
            then.accept(translator, stored);
        } catch (RuntimeException e) {
            log.warn("Telling of a {} of turn {} failed: {}", stored.type(), turn.id().value(), e.toString());
        }
    }
}
