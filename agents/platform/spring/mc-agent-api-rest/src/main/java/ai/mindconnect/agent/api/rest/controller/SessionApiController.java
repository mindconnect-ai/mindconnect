package ai.mindconnect.agent.api.rest.controller;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import io.swagger.v3.oas.annotations.Operation;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.session.SessionSummary;
import ai.mindconnect.agent.api.service.session.StartSessionRequest;
import ai.mindconnect.agent.api.service.session.SubmitTurnRequest;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.TurnRefusedException;

/**
 * External REST API for the chat sessions on agents: session lifecycle, chat
 * streaming, history and working memory; the agents themselves are {@link AgentApiController}'s, the
 * directories {@link SessionDirectoryApiController}'s.
 *
 * <p>Sessions belong to the authenticated caller ({@link CurrentUser}): one is
 * opened for the caller and listed for the caller — for an admin of the
 * namespace with {@code all=true}, the namespace's — and every
 * {@code /sessions/{sessionId}/…} endpoint asks {@link SessionApiService} before
 * it does anything: someone else's session answers 404, exactly like one
 * that does not exist, unless the caller administers the namespace.
 */
@RestController
@RequestMapping("/api")
public class SessionApiController {

    private static final Logger log = LoggerFactory.getLogger(SessionApiController.class);

    private final SessionApiService sessionApiService;
    private final SessionSse sse;

    SessionApiController(SessionApiService sessionApiService, SessionSse sse) {
        this.sessionApiService = sessionApiService;
        this.sse = sse;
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
        SessionSummary started = sessionApiService.startSession(req, caller);
        log.info("Session started: {}", started.id());
        return started;
    }

    @Operation(tags = "Sessions", summary = "Read one of the caller's sessions",
            description = "The session as a list shows it, read anew: also whether the stored agent it was "
                    + "opened on changed since (agentOutdated: AGENT_CHANGED, AGENT_DELETED, or null) and "
                    + "whether the session changed its own copy of the agent (agentChangedInSession). A "
                    + "session keeps the agent's definition as it was when it began. 404 when the session is "
                    + "not the caller's.")
    @GetMapping("/sessions/{sessionId}")
    public SessionSummary getSession(@PathVariable String sessionId, @CurrentUser UserId caller) {
        return sessionApiService.getSession(SessionId.of(sessionId), caller);
    }

    @Operation(tags = "Sessions", summary = "List the caller's sessions for an agent",
            description = "With all=true an admin of the namespace gets every user's sessions of the "
                    + "agent; anyone else gets their own, all or not.")
    @GetMapping("/sessions")
    public List<SessionSummary> getSessions(@RequestParam String agentId,
                                              @RequestParam(defaultValue = "false") boolean all,
                                              @CurrentUser UserId caller) {
        log.info("GET /api/sessions agentId={} all={} user={}", agentId, all, caller);
        List<SessionSummary> sessions = all ? sessionApiService.getEveryUsersSessions(AgentId.of(agentId), caller)
                : sessionApiService.getOwnSessions(AgentId.of(agentId), caller);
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
        SessionApiService.TurnToRun turn = sessionApiService.submit(SessionId.of(sessionId), message, caller);
        log.info("POST /api/sessions/{}/chat ({} characters)", sessionId, message.length());
        return sse.turn(turn.session(), turn.request());
    }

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
        SessionApiService.TurnToRun turn = sessionApiService.submitWithParts(SessionId.of(sessionId), request, caller);
        log.info("POST /api/sessions/{}/chat (json, {} characters, {} parts)", sessionId,
                request.message() == null ? 0 : request.message().length(),
                request.parts() == null ? 0 : request.parts().size());
        return sse.turn(turn.session(), turn.request());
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
        return sse.userEvents(user);
    }

    @Operation(tags = "Sessions", summary = "Cancel the running chat turn",
            description = "Cooperative cancel: 204 if a live turn was signalled, 404 if none is "
                    + "running. The SSE stream still ends with its normal Done event once the "
                    + "loop reaches the next cancel-check point.")
    @DeleteMapping("/sessions/{sessionId}/chat")
    public ResponseEntity<Void> cancel(@PathVariable String sessionId, @CurrentUser UserId caller) {
        boolean cancelled = sessionApiService.cancel(SessionId.of(sessionId), caller);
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
        ManagedSessionHandle session = sessionApiService.sessionStream(SessionId.of(sessionId), caller);
        log.info("GET /api/sessions/{}/stream lastSeq={} deltas={}", sessionId, lastSeq, deltas);
        return sse.sessionEvents(session, lastSeq, deltas, caller);
    }

    @Operation(tags = "Sessions", summary = "Load the session's message history",
            description = "Every message with its place (sequence), when it was kept (sentAt), how long "
                    + "producing it took (durationMillis) and its tokens; the message itself as a session "
                    + "file keeps it — id, turnId, type, content (parts with kind), toolCalls, metadata.")
    @GetMapping("/sessions/{sessionId}/history")
    public List<ManagedMessage> getMessages(@PathVariable String sessionId, @CurrentUser UserId caller) {
        List<ManagedMessage> history = sessionApiService.getMessages(SessionId.of(sessionId), caller);
        log.info("Returning {} message(s) for session {}", history.size(), sessionId);
        return history;
    }

    @Operation(tags = "Sessions", summary = "Delete a session")
    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> deleteSession(@PathVariable String sessionId, @CurrentUser UserId caller) {
        sessionApiService.deleteSession(SessionId.of(sessionId), caller);
        log.info("DELETE /api/sessions/{}", sessionId);
        return ResponseEntity.noContent().build();
    }

    @Operation(tags = "Sessions", summary = "Fork a session as its child",
            description = "A new session under this one with everything said so far, among its children; "
                    + "a running turn goes along with its message and the steps it has finished, and runs "
                    + "on only in this session.")
    @PostMapping("/sessions/{sessionId}/fork-as-child")
    public SessionSummary forkAsChild(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionSummary forked = sessionApiService.forkAsChild(SessionId.of(sessionId), caller);
        log.info("POST /api/sessions/{}/fork-as-child → {}", sessionId, forked.id());
        return forked;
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
        log.info("DELETE /api/sessions/{}/messages fromSeq={} toSeq={}", sessionId, fromSeq, toSeq);
        int deleted = sessionApiService.deleteMessages(SessionId.of(sessionId), fromSeq, toSeq, caller);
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
        log.info("GET /api/sessions/{}/memory", sessionId);
        return sessionApiService.getWorkingMemory(SessionId.of(sessionId), caller);
    }

    @Operation(tags = "Sessions", summary = "Compress the session's working memory",
            description = "Summarises older turns to reclaim context window; returns how many "
                    + "messages were compressed.")
    @PostMapping("/sessions/{sessionId}/compress")
    public ResponseEntity<Map<String, Object>> compressMemory(@PathVariable String sessionId,
                                                              @CurrentUser UserId caller) {
        log.info("POST /api/sessions/{}/compress", sessionId);
        int compressed = sessionApiService.compressMemory(SessionId.of(sessionId), caller);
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
        List<Interruption> open = sessionApiService.openInterruptions(SessionId.of(sessionId), caller);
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
        AnswerDelivery delivery = sessionApiService.answerInterruption(SessionId.of(sessionId), interruptionId, answer,
                caller);
        boolean delivered = delivery.notDelivered().isEmpty();
        log.info("POST /api/sessions/{}/interruptions/{}/answer → delivered={}", sessionId, interruptionId, delivered);
        return ResponseEntity.status(delivered ? HttpStatus.OK : HttpStatus.NOT_FOUND).body(delivery);
    }
}
