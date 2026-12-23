package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.api.service.stream.AttachedFrame;
import ai.mindconnect.agent.api.service.stream.IncompleteFrame;
import ai.mindconnect.agent.api.service.stream.StreamFrame;
import ai.mindconnect.agent.api.service.stream.TurnFrame;
import ai.mindconnect.agent.api.service.stream.UserAttachedFrame;
import ai.mindconnect.agent.api.service.task.UserTaskService;
import ai.mindconnect.agent.management.domain.ManagedSessionEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * The Server-Sent Events of {@link SessionApiController}: a turn as it runs, a session's events with their replay,
 * and what changes about a user's sessions — each frame as compact JSON, each stream kept alive by a heartbeat
 * that notices a client that left. None has a time limit: a turn takes as long as it takes, and the session's and
 * the user's streams are theirs, not a turn's. The application context closes it, and the heartbeat with it.
 */
@Component
final class SessionSse implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SessionSse.class);

    private final ManagementRuntime runtime;
    private final TurnFrameStream frameStream;
    private final UserTaskService userTaskService;
    private final ObjectMapper compactMapper;
    private final StreamHeartbeat heartbeat = new StreamHeartbeat(StreamHeartbeat.EVERY);

    SessionSse(ManagementRuntime runtime, TurnFrameStream frameStream, UserTaskService userTaskService,
               @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper objectMapper) {
        this.runtime = runtime;
        this.frameStream = frameStream;
        this.userTaskService = userTaskService;
        this.compactMapper = frames(objectMapper);
    }

    /**
     * How a frame of every stream of the API is written: as the REST API writes JSON, on one line, and without the
     * fields its type does not use — a frame names what it carries, a client reads a missing field as none.
     */
    static ObjectMapper frames(ObjectMapper host) {
        return WireJson.of(host).copy().disable(SerializationFeature.INDENT_OUTPUT)
                .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
    }

    /**
     * Starts the turn and streams it until it ends, each frame with its number on the session's stream. A turn that
     * waits for an answer ends the stream with an {@code incomplete} frame; the session's stream carries it on once
     * it is answered.
     */
    SseEmitter turn(ManagedSessionHandle session, SessionTurnRequest request) {
        SseEmitter emitter = new SseEmitter(0L);
        var following = frameStream.stream(session.sessionId(), listener -> session.submit(request, listener),
                sinkTo(emitter, session));
        heartbeat.keep(emitter, following::close);
        return emitter;
    }

    /**
     * What changes about {@code user}'s sessions, as the calling thread's scope hears it, after an {@code attached}
     * frame; with {@code tasks} also what happens to the tasks the queue runs for them.
     */
    SseEmitter userEvents(UserId user, boolean tasks) {
        SseEmitter emitter = new SseEmitter(0L);
        var attachedSent = new CountDownLatch(1);
        Consumer<Object> afterAttached = event -> {
            try {
                attachedSent.await();
                send(emitter, StreamFrame.unnumbered(null, event));
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        };
        var sessionSubscription = runtime.sessionManagement().listen(user, event -> afterAttached.accept(ManagedSessionEvent.of(event)));
        var taskSubscription = tasks ? userTaskService.follow(afterAttached::accept) : null;
        Runnable release = () -> {
            sessionSubscription.close();
            if (taskSubscription != null) taskSubscription.close();
        };
        try {
            send(emitter, StreamFrame.unnumbered(null, UserAttachedFrame.now()));
        } catch (Exception e) {
            release.run();
            emitter.completeWithError(e);
            return emitter;
        } finally {
            attachedSent.countDown();
        }
        heartbeat.keep(emitter, release);
        return emitter;
    }

    /**
     * The session's events after {@code lastSequence}, replayed, then live, after an {@code attached} frame with the
     * buffer bounds, the live turn and what waits for an answer; the stream ends when the session is deleted, as
     * its owner hears of their sessions in the calling thread's scope — a session under another, or of no user, is not
     * heard of, so its stream ends only when the client goes.
     */
    SseEmitter sessionEvents(ManagedSessionHandle session, long lastSequence, boolean deltas) {
        UserId owner = session.getManagedSession().userId();
        SessionId id = session.sessionId();
        SseEmitter emitter = new SseEmitter(0L);
        // The replay runs on the channel's drain thread and could outrun the
        // attached frame below — the latch holds event frames until it is out.
        var attachedSent = new CountDownLatch(1);
        var attachment = frameStream.attach(session, lastSequence, deltas, frame -> {
            try {
                attachedSent.await();
                send(emitter, frame);
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });
        try {
            send(emitter, StreamFrame.unnumbered(null, AttachedFrame.of(attachment.firstBufferedSequence(),
                    attachment.latestSequence(), attachment.liveTurnId(), session.getOpenInterruptions())));
        } catch (Exception e) {
            attachment.subscription().close();
            emitter.completeWithError(e);
            return emitter;
        } finally {
            attachedSent.countDown();
        }
        Subscription deleted = owner == null ? () -> { } : runtime.sessionManagement().listen(owner, event -> {
            if (event instanceof SessionLifecycleEvent.Deleted gone && gone.sessionId().equals(id)) {
                heartbeat.end(emitter);
            }
        });
        heartbeat.keep(emitter, () -> {
            attachment.subscription().close();
            deleted.close();
        });
        return emitter;
    }

    @Override
    public void close() {
        heartbeat.close();
    }

    /** The emitter as where a turn's stream goes; a turn that asks is told with what it waits for. */
    private TurnFrameStream.Sink sinkTo(SseEmitter emitter, ManagedSessionHandle session) {
        return new TurnFrameStream.Sink() {
            @Override
            public void frame(long sequence, TurnId turnId, TurnFrame frame) {
                if ("error".equals(frame.type())) {
                    log.error("Chat error for session {}: {}", session.sessionId(), frame.error());
                }
                sendFrame(emitter, new StreamFrame(sequence, turnId.value(), frame));
            }

            @Override
            public void asked(TurnId turnId) {
                sendFrame(emitter, StreamFrame.unnumbered(turnId.value(),
                        IncompleteFrame.of(session.getOpenInterruptions())));
            }

            @Override
            public void ended() {
                log.info("Chat stream of session {} ends", session.sessionId());
                emitter.complete();
            }
        };
    }

    /** One frame as JSON; a stream that broke is closed with the failure. */
    private void sendFrame(SseEmitter emitter, Object frame) {
        try {
            send(emitter, frame);
        } catch (Exception e) {
            emitter.completeWithError(e);
        }
    }

    private void send(SseEmitter emitter, Object frame) throws Exception {
        emitter.send(SseEmitter.event().data(compactMapper.writeValueAsString(frame), MediaType.APPLICATION_JSON));
    }
}
