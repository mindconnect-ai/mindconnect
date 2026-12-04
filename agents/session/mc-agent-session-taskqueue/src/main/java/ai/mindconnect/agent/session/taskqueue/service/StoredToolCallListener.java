package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;

/**
 * Keeps what becomes of a call in the session of its turn: the question it asks and its result
 * are messages there. Each is stored first and told after, as the turn's worker tells what the
 * turn writes, so nobody hears of a message a reload would not show.
 */
final class StoredToolCallListener implements ToolCallListener {

    private static final Logger log = LoggerFactory.getLogger(StoredToolCallListener.class);

    private final SessionStore sessionStore;
    private final SessionEventHub sessionEventHub;
    private final TurnTaskMapper turnTaskMapper;

    StoredToolCallListener(SessionStore sessionStore, SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper) {
        this.sessionStore = sessionStore;
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
    }

    /** The question is a message of the session, then told as the request it is. */
    @Override
    public void asked(AgentContext caller, ToolCall call, ToolOutput.Interrupted question) {
        write(caller.session(), turnTaskMapper.turn(caller.turnId()).orElseThrow(),
                TurnMessage.interruption(call.callId(), call.toolName(), question.kind(), question.details()),
                translator -> translator.interrupted(new Interruption(caller.turnId(), caller.session().id(), question.kind(),
                        call, question.details())));
    }

    /** The result is a message of the session, with how long the call ran. */
    @Override
    public void ended(AgentContext caller, ToolCall call, ToolOutput.Completed output, Duration ran) {
        write(caller.session(), turnTaskMapper.turn(caller.turnId()).orElseThrow(),
                TurnMessage.toolResult(call.callId(), call.toolName(), output.text(), output.failed())
                        .with("durationMs", Math.max(0, ran.toMillis())), translator -> { });
    }

    /**
     * Appends the message as the turn's and tells it, a tool's result as its event first. A store
     * that fails is the caller's failure; a listener that fails loses its event and nothing else.
     */
    private void write(Session session, Turn turn, TurnMessage message, Consumer<SessionEventTranslator> then) {
        TurnMessage stored = sessionStore.append(session.id(), List.of(message.inTurn(turn.id()))).getFirst();
        try {
            SessionEventTranslator translator = eventsOf(session, turn);
            TurnStreamEvent.toolEventsOf(stored).forEach(translator::report);
            translator.report(new TurnStreamEvent.MessageWritten(stored));
            then.accept(translator);
        } catch (RuntimeException e) {
            log.warn("Telling of a {} of turn {} failed: {}", stored.type(), turn.id().value(), e.toString());
        }
    }

    /** Where the turn's events are told, to whoever hears the turn and the turns above it. */
    SessionEventTranslator eventsOf(Session session, Turn turn) {
        return new SessionEventTranslator(sessionEventHub, session, turn, turnTaskMapper.withTurnsAbove(turn.id()),
                turn.parentId());
    }
}
