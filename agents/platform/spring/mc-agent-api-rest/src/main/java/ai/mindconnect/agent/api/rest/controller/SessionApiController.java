package ai.mindconnect.agent.api.rest.controller;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.session.SessionSummary;
import ai.mindconnect.agent.api.service.session.AnswerInterruptionRequest;
import ai.mindconnect.agent.api.service.session.StartSessionRequest;
import ai.mindconnect.agent.api.service.session.SubmitTurnRequest;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.domain.AnswerDelivery;

/**
 * External REST API for the chat sessions on agents: session lifecycle, chat
 * streaming, messages and working memory; the agents themselves are {@link AgentApiController}'s, the
 * directories {@link SessionDirectoryApiController}'s.
 *
 * <p>Sessions belong to the caller the request filter bound: one is opened for
 * the caller and listed for the caller — with {@code all=true}, every session of
 * the agent the runtime lets the caller read — and a session the runtime does not
 * show the caller answers 404, exactly like one that does not exist.
 */
@RestController
@RequestMapping("/api")
public class SessionApiController {

    private static final Logger log = LoggerFactory.getLogger(SessionApiController.class);

    private final SessionApiService sessionApiService;
    private final RunningTurnApiService runningTurnApiService;
    private final SessionSse sse;

    SessionApiController(ManagementRuntime runtime, SessionSse sse) {
        this.sessionApiService = new SessionApiService(runtime, runtime.get(FileStore.class));
        this.runningTurnApiService = new RunningTurnApiService(runtime);
        this.sse = sse;
    }

    @Operation(tags = "Sessions", summary = "Start a chat session",
            description = "Opens a new session for the agent, owned by the authenticated caller; "
                    + "the returned id addresses the chat, messages, working-memory and attachments endpoints. Body "
                    + "{agentId, workingDirectory?, additionalDirectories?}; the session's user is the caller.")
    @PostMapping("/sessions")
    public SessionSummary startSession(@RequestBody StartSessionRequest req) {
        log.info("POST /api/sessions agentId={} workingDirectory={}", req.agentId(), req.workingDirectory());
        SessionSummary started = sessionApiService.startSession(req);
        log.info("Session started: {}", started.id());
        return started;
    }

    @Operation(tags = "Sessions", summary = "Read one of the caller's sessions",
            description = "The session as a list shows it, read anew: also whether the stored agent it was "
                    + "opened on changed since (agentOutdated: agent_changed, agent_deleted, or null) and "
                    + "whether the session changed its own copy of the agent (agentChangedInSession). A "
                    + "session keeps the agent's definition as it was when it began. 404 when the session is "
                    + "not the caller's.")
    @GetMapping("/sessions/{sessionId}")
    public SessionSummary getSession(@PathVariable String sessionId) {
        return sessionApiService.getSession(SessionId.of(sessionId));
    }

    @Operation(tags = "Sessions", summary = "List the sessions under a session",
            description = "The sessions directly under it, as a list shows them: its forks as a child and the "
                    + "sessions of its sub-agents; each names this session as parentId. 404 when the session "
                    + "is not the caller's.")
    @GetMapping("/sessions/{sessionId}/children")
    public ApiList<SessionSummary> getChildSessions(@PathVariable String sessionId) {
        return ApiList.of(sessionApiService.getChildSessions(SessionId.of(sessionId)));
    }

    @Operation(tags = "Sessions", summary = "List the caller's sessions",
            description = "Newest first; with agentId only those on that agent. With agentId and all=true an "
                    + "admin of the namespace gets every user's sessions of the agent; anyone else gets their "
                    + "own, all or not.")
    @GetMapping("/sessions")
    public ApiList<SessionSummary> getSessions(@RequestParam(required = false) String agentId,
                                              @RequestParam(defaultValue = "false") boolean all) {
        log.info("GET /api/sessions agentId={} all={}", agentId, all);
        List<SessionSummary> sessions = agentId == null ? sessionApiService.getOwnSessions()
                : all ? sessionApiService.getEveryUsersSessions(AgentId.of(agentId))
                : sessionApiService.getOwnSessions(AgentId.of(agentId));
        log.info("Found {} session(s)", sessions.size());
        return ApiList.of(sessions);
    }

    @Operation(tags = "Sessions", summary = "Send a chat message (SSE stream)",
            description = "JSON body {message, parts?:[{kind:image|file, fileId}]}. The files were "
                    + "uploaded through POST /api/files; the message carries them as content "
                    + "parts — an image is sent to a vision model as the picture, a PDF to a "
                    + "document-reading model as the document. Submits the message and streams the turn as "
                    + "Server-Sent Events: token deltas, tool calls, task updates, then a final "
                    + "done frame. The stream closes when the turn completes or fails, or with an "
                    + "incomplete frame when it waits for an answer — to a tool approval, to a question "
                    + "to the user: answer with POST …/interruptions/{interruptionId}/answer; the "
                    + "session's stream carries the turn on.")
    @PostMapping(value = "/sessions/{sessionId}/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter submit(@PathVariable String sessionId, @RequestBody SubmitTurnRequest request) {
        SessionApiService.TurnToRun turn = sessionApiService.submit(SessionId.of(sessionId), request);
        log.info("POST /api/sessions/{}/chat ({} characters, {} parts)", sessionId,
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
                    + "is not here — attach to the session's own stream for that. With tasks=true also "
                    + "what happens to the caller's tasks on the queue: task_submitted, task_started, "
                    + "task_suspended, task_woken, task_state_changed and task_terminal, each with taskId, "
                    + "status, sessionId and parentTaskId; GET /api/tasks reads them.")
    @GetMapping(value = "/users/{userId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter userStream(@PathVariable String userId,
                                 @RequestParam(defaultValue = "false") boolean tasks) {
        UserId user = sessionApiService.userOfPath(userId);
        log.info("GET /api/users/{}/stream tasks={}", user, tasks);
        return sse.userEvents(user, tasks);
    }

    @Operation(tags = "Sessions", summary = "Cancel the running chat turn",
            description = "Cooperative cancel: 204 if a live turn was signalled, 404 with the code "
                    + "turn_not_running if none is running. The SSE stream still ends with its normal done frame once "
                    + "the loop reaches the next cancel-check point.")
    @PostMapping("/sessions/{sessionId}/cancel")
    public ResponseEntity<ApiError> cancel(@PathVariable String sessionId) {
        boolean cancelled = sessionApiService.cancel(SessionId.of(sessionId));
        log.info("POST /api/sessions/{}/cancel → cancelled={}", sessionId, cancelled);
        return cancelled ? ResponseEntity.noContent().build()
                : ApiErrorAdvice.answer(ApiError.of(ApiError.Code.TURN_NOT_RUNNING, "No turn runs in session " + sessionId));
    }

    @Operation(tags = "Sessions", summary = "Attach to the session's event stream",
            description = "The reconnect story: replays every buffered event after lastSequence, "
                    + "then continues live — a running turn's partial answer included. The "
                    + "first frame is {type:'attached'} with the buffer bounds, the live "
                    + "turn (null when idle) and the questions that wait (interruptions); a "
                    + "firstBufferedSequence beyond lastSequence+1 means the replay has a gap and the client "
                    + "should read the messages anew. Every following frame carries sequence (the "
                    + "cursor for the next reconnect) and turnId around the usual event payload. "
                    + "The stream stays open across everything — a turn that waits for an answer, "
                    + "the answer, the continuation, later turns, turns the server starts itself — "
                    + "until the client disconnects or the session is deleted; after a dropped "
                    + "connection, reattaching with the last seen sequence is the intended loop. "
                    + "deltas=false leaves out the token and thinking frames, a sub-agent's included, "
                    + "and nothing else; a turn's done frame carries its answer as text either way.")
    @GetMapping(value = "/sessions/{sessionId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sessionStream(@PathVariable String sessionId,
                                    @RequestParam(defaultValue = "0") long lastSequence,
                                    @RequestParam(defaultValue = "true") boolean deltas) {
        ManagedSessionHandle session = sessionApiService.sessionStream(SessionId.of(sessionId));
        log.info("GET /api/sessions/{}/stream lastSequence={} deltas={}", sessionId, lastSequence, deltas);
        return sse.sessionEvents(session, lastSequence, deltas);
    }

    @Operation(tags = "Sessions", summary = "List the session's messages",
            description = "Every message with its place (sequence), when it was kept (sentAt), how long "
                    + "producing it took (durationMillis); the message itself as a session "
                    + "file keeps it — id, turnId, type, content (parts with kind), toolCalls, metadata.")
    @GetMapping("/sessions/{sessionId}/messages")
    public ApiList<ManagedMessage> getMessages(@PathVariable String sessionId) {
        List<ManagedMessage> messages = sessionApiService.getMessages(SessionId.of(sessionId));
        log.info("Returning {} message(s) for session {}", messages.size(), sessionId);
        return ApiList.of(messages);
    }

    @Operation(tags = "Sessions", summary = "Delete a session")
    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> deleteSession(@PathVariable String sessionId) {
        sessionApiService.deleteSession(SessionId.of(sessionId));
        log.info("DELETE /api/sessions/{}", sessionId);
        return ResponseEntity.noContent().build();
    }

    @Operation(tags = "Sessions", summary = "Change a session",
            description = "Merge patch of the session's title and agentId, keyed as the session answers: "
                    + "{\"title\": \"…\"} renames it, {\"agentId\": \"…\"} has it run on that stored agent "
                    + "from now on, as the agent stands now (its own changes to its copy are dropped). Answers "
                    + "the session. 400 (invalid) for another key, 403 (forbidden) for a session the caller may read "
                    + "but not change, 404 (not_found) for one they may not read or an agent there is none of.")
    @PatchMapping("/sessions/{sessionId}")
    public SessionSummary changeSession(@PathVariable String sessionId, @RequestBody JsonNode patch) {
        SessionId id = SessionId.of(sessionId);
        if (!patch.isObject()) throw new IllegalArgumentException("A session is changed by a JSON object");
        patch.fieldNames().forEachRemaining(field -> {
            if (!field.equals("title") && !field.equals("agentId")) {
                throw new IllegalArgumentException("A session's " + field + " is not changed here");
            }
        });
        if (patch.has("title")) {
            sessionApiService.rename(id, text(patch, "title"));
        }
        if (patch.has("agentId")) {
            sessionApiService.useAgent(id, AgentId.of(text(patch, "agentId")));
        }
        log.info("PATCH /api/sessions/{} {}", sessionId, patch.properties().stream().map(Map.Entry::getKey).toList());
        return sessionApiService.getSession(id);
    }

    private static String text(JsonNode patch, String field) {
        if (!patch.get(field).isTextual() || patch.get(field).asText().isBlank()) {
            throw new IllegalArgumentException("A session's " + field + " is a text");
        }
        return patch.get(field).asText();
    }

    @Operation(tags = "Sessions", summary = "Fork a session",
            description = "A new session that starts where this one stands, with everything said so far, under "
                    + "the same parent, owner, agent and directories, and on its own from then on.")
    @PostMapping("/sessions/{sessionId}/fork")
    public SessionSummary fork(@PathVariable String sessionId) {
        SessionSummary forked = sessionApiService.fork(SessionId.of(sessionId));
        log.info("POST /api/sessions/{}/fork → {}", sessionId, forked.id());
        return forked;
    }

    @Operation(tags = "Sessions", summary = "Fork a session as its child",
            description = "A new session under this one with everything said so far, among its children; "
                    + "a running turn goes along with its message and the steps it has finished, and runs "
                    + "on only in this session.")
    @PostMapping("/sessions/{sessionId}/fork-as-child")
    public SessionSummary forkAsChild(@PathVariable String sessionId) {
        SessionSummary forked = sessionApiService.forkAsChild(SessionId.of(sessionId));
        log.info("POST /api/sessions/{}/fork-as-child → {}", sessionId, forked.id());
        return forked;
    }

    @Operation(tags = "Sessions", summary = "Delete a range of messages",
            description = "Removes messages with sequence numbers in [fromSequence, toSequence] from the "
                    + "session history and returns how many were deleted. Refused with 409 while the "
                    + "range holds messages of a turn that has not ended: cancel the turn first.")
    @DeleteMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<Map<String, Object>> deleteMessages(@PathVariable String sessionId,
                                                               @RequestParam int fromSequence,
                                                               @RequestParam int toSequence) {
        log.info("DELETE /api/sessions/{}/messages fromSequence={} toSequence={}", sessionId, fromSequence, toSequence);
        int deleted = sessionApiService.deleteMessages(SessionId.of(sessionId), fromSequence, toSequence);
        return ResponseEntity.ok(Map.of(
                "sessionId", sessionId,
                "deletedMessages", deleted));
    }

    @Operation(tags = "Sessions", summary = "Inspect the session's working memory",
            description = "What the model is sent: the instructions and their tokens, the summary that "
                    + "stands for older messages, every message with whether it is sent (sent), the note "
                    + "it is sent as when compressed (sentAs) and its tokens, and the token totals.")
    @GetMapping("/sessions/{sessionId}/working-memory")
    public WorkingMemory getWorkingMemory(@PathVariable String sessionId) {
        log.info("GET /api/sessions/{}/working-memory", sessionId);
        return sessionApiService.getWorkingMemory(SessionId.of(sessionId));
    }

    @Operation(tags = "Sessions", summary = "Compress the session's working memory",
            description = "Summarises older turns to reclaim context window; returns how many "
                    + "messages were compressed.")
    @PostMapping("/sessions/{sessionId}/compress")
    public ResponseEntity<Map<String, Object>> compressMemory(@PathVariable String sessionId) {
        log.info("POST /api/sessions/{}/compress", sessionId);
        int compressed = sessionApiService.compressMemory(SessionId.of(sessionId));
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
    public ApiList<Interruption> openInterruptions(@PathVariable String sessionId) {
        List<Interruption> open = runningTurnApiService.openInterruptions(SessionId.of(sessionId));
        log.info("GET /api/sessions/{}/interruptions → {} open", sessionId, open.size());
        return ApiList.of(open);
    }

    @Operation(tags = "Sessions", summary = "Answer an interruption",
            description = "The body is a decision on a tool approval — {approved, remember?, text?}: allow "
                    + "once, allow the tool for the rest of the session (remember: \"session\", only with true), or reject "
                    + "with a note for the model (text, only with false) — or a reply in words to every other "
                    + "kind — {text}, which becomes the call's result. No stream: the turn goes on the moment "
                    + "the answer arrives, seen on the session's event stream. The response says what became "
                    + "of the answer ({turns, notDelivered}): 200 when it was delivered; 404 with the answer "
                    + "under notDelivered when nothing waits under that id — somebody answered first, the "
                    + "approval time limit rejected the call, its turn has ended, or no such call asked; 409 "
                    + "with the code wrong_kind when the question is of the other kind and stays open; 400 "
                    + "for a body that is neither a decision nor a reply, mixes both, or has other keys.")
    @PostMapping("/sessions/{sessionId}/interruptions/{interruptionId}/answer")
    public ResponseEntity<AnswerDelivery> answerInterruption(@PathVariable String sessionId,
                                                             @PathVariable String interruptionId,
                                                             @RequestBody AnswerInterruptionRequest answer) {
        AnswerDelivery delivery = runningTurnApiService.answerInterruption(SessionId.of(sessionId), interruptionId, answer);
        boolean delivered = delivery.notDelivered().isEmpty();
        log.info("POST /api/sessions/{}/interruptions/{}/answer → delivered={}", sessionId, interruptionId, delivered);
        return ResponseEntity.status(delivered ? HttpStatus.OK : HttpStatus.NOT_FOUND).body(delivery);
    }
}
