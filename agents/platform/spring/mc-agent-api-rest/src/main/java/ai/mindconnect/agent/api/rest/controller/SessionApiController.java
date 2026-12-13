package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.service.dto.*;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.stream.AttachedFrame;
import ai.mindconnect.agent.api.service.stream.IncompleteFrame;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.stream.UserEventFrame;
import ai.mindconnect.agent.api.service.stream.TurnFrame;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * External REST API for the chat sessions on agents: session lifecycle, chat
 * streaming, history and working memory; the agents themselves are {@link AgentApiController}'s, the
 * directories {@link SessionDirectoryApiController}'s.
 *
 * <p>Sessions belong to the authenticated caller ({@link CurrentUser}): one is
 * opened for the caller and listed for the caller — for an admin of the
 * namespace with {@code all=true}, the namespace's — and every
 * {@code /sessions/{sessionId}/…} endpoint asks {@link SessionAccess} before
 * it does anything: someone else's session answers 404, exactly like one
 * that does not exist, unless the caller administers the namespace.
 */
@RestController
@RequestMapping("/api")
public class SessionApiController {

    private static final Logger log = LoggerFactory.getLogger(SessionApiController.class);

    /** The runtime in the request's scope: where a session is opened as a handle for its turns. */
    private final ScopedManagement scopedManagement;
    private final TurnFrameStream frameStream;
    private final SessionManagement management;
    /** Asked for what only some assemblies have: a service is looked up when it is needed. */
    private final PluginRegistry registry;
    private final SessionStarter sessionStarter;
    private final SessionFileService sessionFileService;
    private final SessionAccess sessionAccess;
    private final ObjectMapper compactMapper;
    private final StreamHeartbeat heartbeat = new StreamHeartbeat(StreamHeartbeat.EVERY);

    public SessionApiController(ScopedManagement scopedManagement, TurnFrameStream frameStream, PluginRegistry registry,
                                SessionStarter sessionStarter, SessionFileService sessionFileService, SessionAccess sessionAccess,
                                ObjectMapper objectMapper) {
        this.scopedManagement = scopedManagement;
        this.frameStream = frameStream;
        this.management = registry.get(SessionManagement.class);
        this.registry = registry;
        this.sessionStarter = sessionStarter;
        this.sessionFileService = sessionFileService;
        this.sessionAccess = sessionAccess;
        this.compactMapper = objectMapper.copy().disable(SerializationFeature.INDENT_OUTPUT);
    }

    /** What the user sent was refused by a guard before a turn existed: the client's request, so a bad one. */
    @ExceptionHandler(TurnRefusedException.class)
    public ResponseEntity<Map<String, String>> refused(TurnRefusedException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    /** A request that names an unknown file or part kind is the caller's mistake: 400, not 500. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "bad request" : e.getMessage()));
    }

    @Operation(tags = "Sessions", summary = "Start a chat session",
            description = "Opens a new session for the agent, owned by the authenticated caller; "
                    + "the returned id addresses chat, history, memory and file endpoints. Body "
                    + "{agentId, workingDirectory?, additionalDirectories?}; the session's user is the caller.")
    @PostMapping("/sessions")
    public SessionSummary startSession(@RequestBody StartSessionRequest req, @CurrentUser UserId caller) {
        log.info("POST /api/sessions agentId={} user={} workingDirectory={}",
                req.agentId(), caller, req.workingDirectory());
        ManagedSession opened = sessionStarter.startSession(
                AgentId.of(req.agentId()), caller, null, req.workingDirectory(), req.additionalDirectories());
        log.info("Session started: {}", opened.id().value());
        return answered(opened);
    }

    /** The session with the turn underway in it: what a list of sessions shows as busy or waiting. */
    private SessionSummary answered(ManagedSession session) {
        return SessionSummary.of(session, scopedManagement.openExistingSession(session.id())
                .flatMap(SessionHandle::findUnfinishedTurn).map(TurnHandle::getTurn));
    }

    @Operation(tags = "Sessions", summary = "Read one of the caller's sessions",
            description = "The session as a list shows it, read anew: also whether the stored agent it was "
                    + "opened on changed since (agentOutdated: AGENT_CHANGED, AGENT_DELETED, or null) and "
                    + "whether the session changed its own copy of the agent (agentChangedInSession). A "
                    + "session keeps the agent's definition as it was when it began. 404 when the session is "
                    + "not the caller's.")
    @GetMapping("/sessions/{sessionId}")
    public SessionSummary getSession(@PathVariable String sessionId, @CurrentUser UserId caller) {
        return answered(management.getSession(accessible(sessionId, caller, AccessAction.READ)));
    }

    @Operation(tags = "Sessions", summary = "List the caller's sessions for an agent",
            description = "With all=true an admin of the namespace gets every user's sessions of the "
                    + "agent; anyone else gets their own, all or not.")
    @GetMapping("/sessions")
    public List<SessionSummary> getSessions(@RequestParam String agentId,
                                              @RequestParam(defaultValue = "false") boolean all,
                                              @CurrentUser UserId caller) {
        log.info("GET /api/sessions agentId={} all={} user={}", agentId, all, caller);
        List<SessionSummary> sessions = sessionAccess
                .getSessions(caller, AgentId.of(agentId), all).stream()
                .map(this::answered).toList();
        log.info("Found {} session(s)", sessions.size());
        return sessions;
    }

    @Operation(tags = "Sessions", summary = "Send a chat message (SSE stream)",
            description = "Submits the message (plain-text body) and streams the turn as "
                    + "Server-Sent Events: token deltas, tool calls, task updates, then a final "
                    + "Done frame. The stream closes when the turn completes or fails, or with an "
                    + "incomplete frame when it waits for an answer — to a tool approval, to a question "
                    + "to the user: answer with POST …/interruptions/{interruptionId}/answer; the "
                    + "session's stream carries the turn on.")
    @PostMapping(value = "/sessions/{sessionId}/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter submit(@PathVariable String sessionId, @RequestBody String message,
                                @CurrentUser UserId caller) {
        ManagedSessionHandle session = opened(sessionId, caller, AccessAction.WRITE);
        log.info("POST /api/sessions/{}/chat message=\"{}\"", sessionId,
                message.length() > 80 ? message.substring(0, 80) + "…" : message);
        return streamTurn(session, List.of(new ContentPart.Text(message)));
    }

    /** What a model does not read stands in as a placeholder line. */
    @Operation(tags = "Sessions", summary = "Send a chat message with files (SSE stream)",
            description = "JSON body {message, parts:[{kind:image|file, fileId}]}. The files were "
                    + "uploaded through POST /api/files; the message carries them as content "
                    + "parts — an image is sent to a vision model as the picture, a PDF to a "
                    + "document-reading model as the document. Streams the turn as Server-Sent "
                    + "Events like the plain-text variant.")
    @PostMapping(value = "/sessions/{sessionId}/chat", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter submitWithParts(@PathVariable String sessionId,
                                      @RequestBody SubmitTurnRequest request,
                                      @CurrentUser UserId caller) {
        ManagedSessionHandle session = opened(sessionId, caller, AccessAction.WRITE);
        String message = request.message() == null ? "" : request.message();
        log.info("POST /api/sessions/{}/chat (json) message=\"{}\" parts={}", sessionId,
                message.length() > 80 ? message.substring(0, 80) + "…" : message,
                request.parts() == null ? 0 : request.parts().size());
        List<ContentPart> files = (request.parts() == null ? List.<SubmitTurnRequest.Part>of() : request.parts()).stream()
                .map(part -> sessionFileService.partOf(part.fileId(), part.kind(), caller)).toList();
        return streamTurn(session, sessionFileService.message(message, files));
    }

    /**
     * Starts the turn and streams it as Server-Sent Events until it ends. A turn
     * that waits for an answer ends the stream with an {@code incomplete}
     * frame; the session's stream carries it on once it is answered.
     */
    private SseEmitter streamTurn(SessionHandle session, List<ContentPart> parts) {
        // No time limit: a turn takes as long as it takes; the heartbeat notices a client that left.
        SseEmitter emitter = new SseEmitter(0L);
        var following = frameStream.stream(listener -> session.submit(SessionTurnRequest.of(parts), listener),
                sinkTo(emitter, session));
        heartbeat.keep(emitter, following::close);
        return emitter;
    }

    /** The emitter as where a turn's stream goes; a turn that asks is told with what it waits for. */
    private TurnFrameStream.Sink sinkTo(SseEmitter emitter, SessionHandle session) {
        return new TurnFrameStream.Sink() {
            @Override
            public void frame(TurnFrame frame) {
                sendFrame(emitter, frame);
            }

            @Override
            public void asked(TurnId turnId) {
                sendFrame(emitter, IncompleteFrame.of(turnId.value(), session.getOpenInterruptions()));
            }

            @Override
            public void ended(String error) {
                endStream(emitter, session.sessionId(), error);
            }
        };
    }

    /** One frame as JSON; a stream that broke is closed with the failure. */
    private void sendFrame(SseEmitter emitter, Object frame) {
        try {
            emitter.send(SseEmitter.event().data(compactMapper.writeValueAsString(frame),
                    MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            emitter.completeWithError(e);
        }
    }

    /**
     * Ends the stream of a turn, a failed one after its {@code error} frame. Completed either way: the
     * failure is the turn's and the client has read it, so it is none of the request's for the
     * container to answer again.
     */
    private void endStream(SseEmitter emitter, SessionId sessionId, String error) {
        if (error != null) {
            log.error("Chat error for session {}: {}", sessionId, error);
            try {
                emitter.send(SseEmitter.event().data(
                        compactMapper.writeValueAsString(TurnFrame.error(error)), MediaType.APPLICATION_JSON));
            } catch (Exception gone) {
                // The client left before the frame: nobody is there to tell, and the stream ends below.
            }
        } else {
            log.info("Chat complete for session {}", sessionId);
        }
        emitter.complete();
    }

    @Operation(tags = "Sessions", summary = "Attach to the caller's event stream",
            description = "The path names the caller — their own user id or 'me'; any other user "
                    + "answers 404. What changes about the caller's sessions, across all of them: "
                    + "session_started, session_titled, session_status and session_deleted — what a "
                    + "session list or a notification needs, without attaching to any session. The "
                    + "first frame is {type:'attached'}; the stream tells what changes from then on, "
                    + "and a client that was away reads the list of sessions anew. What a turn says "
                    + "is not here — attach to the session's own stream for that.")
    @GetMapping(value = "/users/{userId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter userStream(@PathVariable String userId, @CurrentUser UserId caller) {
        UserId user = UserPaths.requireSelf(userId, caller);
        log.info("GET /api/users/{}/stream", user);
        // No time limit: the stream is the user's, not a turn's; the heartbeat notices a client that left.
        SseEmitter emitter = new SseEmitter(0L);

        var attachedSent = new java.util.concurrent.CountDownLatch(1);
        var subscription = management.listen(user, event -> {
            try {
                attachedSent.await();
                emitter.send(SseEmitter.event().data(
                        compactMapper.writeValueAsString(UserEventFrame.of(event)), MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });
        try {
            emitter.send(SseEmitter.event().data(
                    compactMapper.writeValueAsString(UserEventFrame.Attached.now()), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            subscription.close();
            emitter.completeWithError(e);
            return emitter;
        } finally {
            attachedSent.countDown();
        }
        heartbeat.keep(emitter, subscription::close);
        return emitter;
    }

    @Operation(tags = "Sessions", summary = "Cancel the running chat turn",
            description = "Cooperative cancel: 204 if a live turn was signalled, 404 if none is "
                    + "running. The SSE stream still ends with its normal Done event once the "
                    + "loop reaches the next cancel-check point.")
    @DeleteMapping("/sessions/{sessionId}/chat")
    public ResponseEntity<Void> cancel(@PathVariable String sessionId, @CurrentUser UserId caller) {
        boolean cancelled = opened(sessionId, caller, AccessAction.WRITE).cancel().isPresent();
        log.info("DELETE /api/sessions/{}/chat → cancelled={}", sessionId, cancelled);
        return cancelled ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @Operation(tags = "Sessions", summary = "Attach to the session's event stream",
            description = "The reconnect story: replays every buffered event after lastSeq, "
                    + "then continues live — a running turn's partial answer included. The "
                    + "first frame is {type:'attached'} with the buffer bounds, the live "
                    + "turn (null when idle) and the questions that wait (interruptions); a "
                    + "firstBufferedSeq beyond lastSeq+1 means the replay has a gap and the client "
                    + "should refresh from the history. Every following frame carries seq (the "
                    + "cursor for the next reconnect), turnId and run around the usual event payload. "
                    + "The stream stays open across everything — a turn that waits for an answer, "
                    + "the answer, the continuation, later turns, turns the server starts itself — "
                    + "until the client disconnects or the session is deleted; after a dropped "
                    + "connection, reattaching with the last seen seq is the intended loop. "
                    + "deltas=false leaves out the token and thinking frames, a sub-agent's included, "
                    + "and nothing else; a turn's done frame carries its answer as text either way.")
    @GetMapping(value = "/sessions/{sessionId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sessionStream(@PathVariable String sessionId,
                                    @RequestParam(defaultValue = "0") long lastSeq,
                                    @RequestParam(defaultValue = "true") boolean deltas,
                                    @CurrentUser UserId caller) {
        ManagedSessionHandle session = opened(sessionId, caller, AccessAction.READ);
        SessionId id = session.sessionId();
        log.info("GET /api/sessions/{}/stream lastSeq={} deltas={}", sessionId, lastSeq, deltas);
        // No time limit: the stream is the session's, not a turn's; the heartbeat notices a client that left.
        SseEmitter emitter = new SseEmitter(0L);

        // The replay runs on the channel's drain thread and could outrun the
        // attached frame below — the latch holds event frames until it is out.
        var attachedSent = new java.util.concurrent.CountDownLatch(1);
        var attachment = frameStream.attach(session, lastSeq, deltas, frame -> {
            try {
                attachedSent.await();
                emitter.send(SseEmitter.event().data(compactMapper.writeValueAsString(frame),
                        MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });
        try {
            emitter.send(SseEmitter.event().data(
                    compactMapper.writeValueAsString(new AttachedFrame("attached",
                            attachment.firstBufferedSeq(), attachment.latestSeq(),
                            attachment.liveTurnId(), attachment.liveTurnId() == null ? null : 1,
                            session.getOpenInterruptions())),
                    MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            attachment.subscription().close();
            emitter.completeWithError(e);
            return emitter;
        } finally {
            attachedSent.countDown();
        }
        // A session that is deleted has nothing more to say: its stream ends.
        var deleted = management.listen(caller, event -> {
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

    @Operation(tags = "Sessions", summary = "Load the session's message history",
            description = "Every message with its place (sequence), when it was kept (sentAt), how long "
                    + "producing it took (durationMillis) and its tokens; the message itself as a session "
                    + "file keeps it — id, turnId, type, content (parts with kind), toolCalls, metadata.")
    @GetMapping("/sessions/{sessionId}/history")
    public List<ManagedMessage> getMessages(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        log.info("GET /api/sessions/{}/history", sessionId);
        List<ManagedMessage> history = management.getMessages(id);
        log.info("Returning {} message(s) for session {}", history.size(), sessionId);
        return history;
    }

    @Operation(tags = "Sessions", summary = "Delete a session")
    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> deleteSession(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.DELETE);
        log.info("DELETE /api/sessions/{}", sessionId);
        management.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(tags = "Sessions", summary = "Fork a session as its child",
            description = "A new session under this one with everything said so far, among its children; "
                    + "a running turn goes along with its message and the steps it has finished, and runs "
                    + "on only in this session.")
    @PostMapping("/sessions/{sessionId}/fork-as-child")
    public SessionSummary forkAsChild(@PathVariable String sessionId, @CurrentUser UserId caller) {
        ManagedSession forked = management.forkAsChild(accessible(sessionId, caller, AccessAction.WRITE));
        log.info("POST /api/sessions/{}/fork-as-child → {}", sessionId, forked.id().value());
        return SessionSummary.of(forked, Optional.empty());
    }

    @Operation(tags = "Sessions", summary = "Delete a range of messages",
            description = "Removes messages with sequence numbers in [fromSeq, toSeq] from the "
                    + "session history and returns how many were deleted. Refused with 409 while the "
                    + "range holds messages of a turn that has not ended: cancel the turn first.")
    @DeleteMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<Map<String, Object>> deleteMessages(@PathVariable String sessionId,
                                                               @RequestParam int fromSeq,
                                                               @RequestParam int toSeq,
                                                               @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        log.info("DELETE /api/sessions/{}/messages fromSeq={} toSeq={}", sessionId, fromSeq, toSeq);
        if (fromSeq > toSeq) throw new IllegalArgumentException("fromSeq must be <= toSeq");
        int deleted;
        try {
            deleted = management.deleteMessagesInRange(id, fromSeq, toSeq);
        } catch (IllegalStateException turnUnderWay) {
            throw new ConflictException(ApiError.Code.UNFINISHED_TURN, turnUnderWay.getMessage());
        }
        return ResponseEntity.ok(Map.of(
                "sessionId", sessionId,
                "deletedMessages", deleted));
    }

    @Operation(tags = "Sessions", summary = "Inspect the session's working memory",
            description = "What the model is sent: the instructions and their tokens, the summary that "
                    + "stands for older messages, every message with whether it is sent (sent), the note "
                    + "it is sent as when compressed (sentAs) and its tokens, and the token totals.")
    @GetMapping("/sessions/{sessionId}/memory")
    public WorkingMemory getWorkingMemory(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        log.info("GET /api/sessions/{}/memory", sessionId);
        return registry.get(MemoryInspection.class).inspect(id);
    }

    @Operation(tags = "Sessions", summary = "Compress the session's working memory",
            description = "Summarises older turns to reclaim context window; returns how many "
                    + "messages were compressed.")
    @PostMapping("/sessions/{sessionId}/compress")
    public ResponseEntity<Map<String, Object>> compressMemory(@PathVariable String sessionId,
                                                              @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        log.info("POST /api/sessions/{}/compress", sessionId);
        int compressed = registry.get(MemoryCompaction.class).compact(id);
        return ResponseEntity.ok(Map.of(
                "sessionId", sessionId,
                "compressedMessages", compressed));
    }

    @Operation(tags = "Sessions", summary = "List the open interruptions",
            description = "What tool calls of this conversation ask a person and nobody has answered "
                    + "yet, of every kind — a tool approval, a question to the user — a sub-agent's "
                    + "like the session's own. The stream tells of a question only in the moment it "
                    + "is asked, so a client that connects later (or reattaches after a restart) "
                    + "rebuilds its cards from here. 404 when the session is not the caller's.")
    @GetMapping("/sessions/{sessionId}/interruptions")
    public List<Interruption> openInterruptions(@PathVariable String sessionId, @CurrentUser UserId caller) {
        List<Interruption> open = opened(sessionId, caller, AccessAction.READ).getOpenInterruptions();
        log.info("GET /api/sessions/{}/interruptions → {} open", sessionId, open.size());
        return open;
    }

    @Operation(tags = "Sessions", summary = "Answer an interruption",
            description = "The body is a decision on a tool approval — {approved, remember?, text?}: allow "
                    + "once, allow the tool for the rest of the session (remember, only with true), or reject "
                    + "with a note for the model (text, only with false) — or a reply in words to every other "
                    + "kind — {text}, which becomes the call's result. No stream: the turn goes on the moment "
                    + "the answer arrives, seen on the session's event stream. The response says what became "
                    + "of the answer ({turns, notDelivered}): 200 when it was delivered; 404 with the answer "
                    + "under notDelivered when nothing waits under that id — somebody answered first, the "
                    + "approval time limit rejected the call, its turn has ended, or no such call asked; 409 "
                    + "with the code WRONG_KIND when the question is of the other kind and stays open; 400 "
                    + "for a body that is neither a decision nor a reply, mixes both, or has other keys.")
    @PostMapping("/sessions/{sessionId}/interruptions/{interruptionId}/answer")
    public ResponseEntity<AnswerDelivery> answerInterruption(@PathVariable String sessionId,
                                                             @PathVariable String interruptionId,
                                                             @RequestBody Map<String, Object> answer,
                                                             @CurrentUser UserId caller) {
        ManagedSessionHandle session = opened(sessionId, caller, AccessAction.WRITE);
        InterruptionAnswer given = InterruptionAnswer.of(interruptionId, answer);
        AnswerDelivery delivery = ConflictException.requireRightKind(session.submitResume(List.of(given)), given);
        boolean delivered = delivery.notDelivered().isEmpty();
        log.info("POST /api/sessions/{}/interruptions/{}/answer → delivered={}", sessionId, interruptionId, delivered);
        return ResponseEntity.status(delivered ? HttpStatus.OK : HttpStatus.NOT_FOUND).body(delivery);
    }

    @jakarta.annotation.PreDestroy
    void stopHeartbeat() {
        heartbeat.close();
    }

    /** The session's id once the caller may do {@code action} with it ({@link SessionAccess#require}). */
    private SessionId accessible(String sessionId, UserId caller, AccessAction action) {
        SessionId id = SessionId.of(sessionId);
        sessionAccess.require(id, caller, action);
        return id;
    }

    /**
     * A handle on the session for its turns, once the caller may do {@code action} with it
     * ({@link #accessible}): the handle asks the access policy again for the request's scope, whose user is
     * the caller.
     */
    private ManagedSessionHandle opened(String sessionId, UserId caller, AccessAction action) {
        return scopedManagement.openExistingSession(accessible(sessionId, caller, action)).orElseThrow(() ->
                new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such session"));
    }
}
