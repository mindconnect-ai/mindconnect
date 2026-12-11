package ai.mindconnect.agentrest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import java.nio.file.Path;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agentrest.dto.AgentToolJson;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.agentrest.stream.AttachedFrame;
import ai.mindconnect.agentrest.dto.CreateAgentRequest;
import ai.mindconnect.agentrest.stream.IncompleteFrame;
import ai.mindconnect.agentrest.dto.SessionMessageResponse;
import ai.mindconnect.agentrest.dto.SessionResponse;
import ai.mindconnect.agentrest.dto.StartSessionRequest;
import ai.mindconnect.agentrest.dto.AnswerDeliveryJson;
import ai.mindconnect.agentrest.dto.ConflictJson;
import ai.mindconnect.agentrest.service.ConflictException;
import ai.mindconnect.agentrest.dto.InterruptionAnswerJson;
import ai.mindconnect.agentrest.dto.InterruptionJson;
import ai.mindconnect.agentrest.dto.UpdateToolsRequest;
import ai.mindconnect.agentrest.stream.UserEventFrame;
import ai.mindconnect.agentrest.dto.WorkingMemoryResponse;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.filestore.domain.FileId;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * External REST API for agents and their chat sessions: agent CRUD, session
 * lifecycle, chat streaming, history and working memory.
 *
 * <p>Sessions belong to the authenticated caller ({@link CurrentUser}): one is
 * opened for the caller and listed for the caller — for an admin of the
 * namespace with {@code all=true}, the namespace's — and every
 * {@code /sessions/{sessionId}/…} endpoint asks {@link SessionAccess} before
 * it does anything: someone else's session answers 404, exactly like one
 * that does not exist, unless the caller administers the namespace. Agents are operator configuration and stay open to
 * every authenticated caller.
 */
@RestController
@RequestMapping("/api")
public class AgentApiController {

    private static final Logger log = LoggerFactory.getLogger(AgentApiController.class);

    private final WorkingDirPolicy workingDirPolicy;
    private final ai.mindconnect.agentrest.service.SessionTurns sessionTurns;
    private final ai.mindconnect.agentrest.service.TurnFrameStream frameStream;
    private final ai.mindconnect.agent.management.port.in.SessionManagement management;
    private final MemoryCompaction compaction;
    /** Asked for what only some assemblies have: a service is looked up when it is needed. */
    private final PluginRegistry registry;
    private final ai.mindconnect.agentrest.service.ChatOpening chatOpener;
    private final ai.mindconnect.filestore.port.out.FileStore fileStore;
    private final SessionAccess sessionAccess;
    private final ObjectMapper compactMapper;
    private final ai.mindconnect.agent.management.directory.WorkingDirBrowser dirBrowser;
    private final StreamHeartbeat heartbeat = new StreamHeartbeat(StreamHeartbeat.EVERY);

    public AgentApiController(WorkingDirPolicy workingDirPolicy,
                            ai.mindconnect.agentrest.service.SessionTurns sessionTurns,
                            ai.mindconnect.agentrest.service.TurnFrameStream frameStream,
                            PluginRegistry registry,
                            MemoryCompaction compaction,
                            ai.mindconnect.agentrest.service.ChatOpening chatOpener,
                            ai.mindconnect.filestore.port.out.FileStore fileStore,
                            SessionAccess sessionAccess,
                            ObjectMapper objectMapper,
                            @org.springframework.lang.Nullable
                            ai.mindconnect.agent.management.directory.WorkingDirBrowser dirBrowser) {
        // A host that defines no browser gets one over the directory
        // policy — the same tree, without a bean to declare.
        this.dirBrowser = dirBrowser != null ? dirBrowser
                : new ai.mindconnect.agent.management.directory.WorkingDirBrowser(workingDirPolicy);
        this.workingDirPolicy = workingDirPolicy;
        this.sessionTurns = sessionTurns;
        this.frameStream = frameStream;
        this.management = registry.get(ai.mindconnect.agent.management.port.in.SessionManagement.class);
        this.compaction = compaction;
        this.registry = registry;
        this.chatOpener = chatOpener;
        this.fileStore = fileStore;
        this.sessionAccess = sessionAccess;
        this.compactMapper = objectMapper.copy().disable(
                com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT);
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

    @Operation(tags = "Agents", summary = "Create an agent",
            description = "Creates an agent; it starts with no tools. Without `llmConfigName` it runs on the "
                    + "installation's default config; where there is none, the request is refused with 400.")
    @PostMapping("/agents")
    public ManagedAgent createAgent(@RequestBody CreateAgentRequest req) {
        log.info("POST /api/agents name={}", req.name());
        String model = req.llmConfigName() != null && !req.llmConfigName().isBlank() ? req.llmConfigName()
                : registry.find(DefaultModel.class).map(DefaultModel::configName).orElseThrow(() ->
                        new IllegalArgumentException("Name the LLM config the agent runs on in llmConfigName: "
                                + "this installation has no default config to give it"));
        ManagedAgent agent = agents().create(ManagedAgent.of(AgentDefinition.of(req.name(), model)
                .withDescription(req.description() == null ? "" : req.description())
                .withInstructions(req.systemPrompt() == null ? "" : req.systemPrompt()))
                .shownAs(Optional.empty(), Optional.empty(), Optional.ofNullable(req.welcomeMessage())));
        log.info("Created agent: {} ({})", agent.definition().name(), agent.id());
        return agent;
    }

    /** How an agent's skills are picked: {@code ALL}, {@code NONE} or {@code SPECIFIC} with the names. */
    public record SkillsSetting(String mode, List<String> names) { }

    /**
     * Partial update: absent (null) fields keep their current value. {@code version},
     * when given, is the agent's version as read: the update is refused with 409 if the
     * agent was saved since.
     */
    public record UpdateAgentRequest(String name, String description, String systemPrompt,
                                     String welcomeMessage, String llmConfigName,
                                     Integer maxIterations, List<String> responseReviewers,
                                     List<String> callableAgents, SkillsSetting skills, Long version) { }

    @Operation(tags = "Agents", summary = "Update an agent",
            description = "Partial update — absent (null) fields keep their current value. "
                    + "Covers the same fields as the admin UI's edit form. Send the agent's "
                    + "`version` as you read it to have the update refused with 409 when the "
                    + "agent was saved since; without it the update is applied to the agent as stored.")
    @PutMapping("/agents/{agentId}")
    public ManagedAgent updateAgent(@PathVariable String agentId,
                                    @RequestBody UpdateAgentRequest req) {
        log.info("PUT /api/agents/{}", agentId);
        return changeAgent(agentId, req.version(), stored -> {
            AgentDefinition definition = stored.definition();
            if (req.name() != null) definition = definition.withName(req.name());
            if (req.description() != null) definition = definition.withDescription(req.description());
            if (req.systemPrompt() != null) definition = definition.withInstructions(req.systemPrompt());
            if (req.llmConfigName() != null && !req.llmConfigName().isBlank()) {
                definition = definition.withModelSettings(ModelSettings.of(req.llmConfigName()));
            }
            if (req.maxIterations() != null) definition = definition.withMaxRounds(req.maxIterations());
            if (req.callableAgents() != null) definition = definition.withSubAgents(req.callableAgents());
            if (req.skills() != null) {
                switch (req.skills().mode() == null ? "ALL" : req.skills().mode().toUpperCase(java.util.Locale.ROOT)) {
                    case "NONE" -> definition = definition.withSkills(List.of());
                    case "SPECIFIC" -> definition = definition.withSkills(
                            req.skills().names() == null ? List.of() : req.skills().names());
                    case "ALL" -> definition = definition.withEverySkill();
                    default -> throw new IllegalArgumentException("There is no skills mode " + req.skills().mode());
                }
            }
            if (req.responseReviewers() != null) {
                definition = ResponseReviewPlugin.withReviewers(definition, req.responseReviewers());
            }
            return stored.withDefinition(definition)
                    .shownAs(stored.group(), stored.icon(),
                            Optional.ofNullable(req.welcomeMessage()).or(stored::welcomeMessage));
        });
    }

    @Operation(tags = "Agents", summary = "Delete an agent")
    @DeleteMapping("/agents/{agentId}")
    public ResponseEntity<Void> deleteAgent(@PathVariable String agentId) {
        log.info("DELETE /api/agents/{}", agentId);
        AgentId id = AgentId.of(agentId);
        if (agents().findAgentById(id).isEmpty()) return ResponseEntity.notFound().build();
        agents().delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(tags = "Agents", summary = "Duplicate an agent",
            description = "Creates \"{name}-copy\" with a fresh id and the same tools.")
    @PostMapping("/agents/{agentId}/copy")
    public ResponseEntity<ManagedAgent> copyAgent(@PathVariable String agentId) {
        log.info("POST /api/agents/{}/copy", agentId);
        AgentId id = AgentId.of(agentId);
        if (agents().findAgentById(id).isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(agents().copy(id));
    }

    @Operation(tags = "Agents", summary = "Replace an agent's tools",
            description = "Sets the complete tool list — tools not in the request are removed.")
    @PutMapping("/agents/{agentId}/tools")
    public ManagedAgent updateTools(@PathVariable String agentId,
                                    @RequestBody UpdateToolsRequest req) {
        log.info("PUT /api/agents/{}/tools count={}", agentId, req.tools().size());
        // A tool sent switched off is one the agent does not have.
        List<ToolBinding> tools = AgentToolJson.bindings(req.tools());
        return changeAgent(agentId, null,
                stored -> stored.withDefinition(stored.definition().withToolBindings(tools)));
    }

    @Operation(tags = "Agents", summary = "List agents")
    @GetMapping("/agents")
    public List<ManagedAgent> getAgents() {
        log.info("GET /api/agents");
        return agents().getAgents();
    }

    @Operation(tags = "Agents", summary = "Get an agent")
    @GetMapping("/agents/{agentId}")
    public ResponseEntity<ManagedAgent> findAgent(@PathVariable String agentId) {
        log.info("GET /api/agents/{}", agentId);
        return agents().findAgentById(AgentId.of(agentId))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }

    /**
     * 404 for an agent the caller may not read, as for one that does not exist.
     *
     * @param version the agent's version as the caller read it; {@code null} applies to the agent as stored
     */
    private ManagedAgent changeAgent(String agentId, Long version,
                                     java.util.function.UnaryOperator<ManagedAgent> change) {
        AgentId id = AgentId.of(agentId);
        ManagedAgent stored = agents().findAgentById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "No such agent"));
        return agents().update(id, version != null ? version : stored.version(), change);
    }

    @Operation(tags = "Sessions", summary = "Start a chat session",
            description = "Opens a new session for the agent, owned by the authenticated caller; "
                    + "the returned id addresses chat, history, memory and file endpoints. Body "
                    + "{agentId} — a userId still sent by an older client is ignored.")
    @PostMapping("/sessions")
    public SessionResponse startSession(@RequestBody StartSessionRequest req, @CurrentUser UserId caller) {
        log.info("POST /api/sessions agentId={} user={} workingDir={}",
                req.agentId(), caller, req.workingDir());
        ManagedSession opened = chatOpener.open(
                AgentId.of(req.agentId()), caller, null, req.workingDir(), req.additionalDirs());
        log.info("Session started: {}", opened.id().value());
        return answered(opened);
    }

    @Operation(tags = "Sessions", summary = "List the directories the caller may work in",
            description = "One level of the server's tree under `mindconnect.tools.working-dir-root` "
                    + "(the caller's own root when it carries `{user}`): the directory at `path`, its "
                    + "parent, its sub-directories. Without `path`, the root. 400 when `path` lies "
                    + "outside the root or is no directory.")
    @GetMapping("/directories")
    public ai.mindconnect.agent.management.directory.WorkingDirBrowser.Listing listDirectories(
            @RequestParam(required = false) String path, @CurrentUser UserId caller) {
        return dirBrowser.list(caller.value(), path);
    }

    @Operation(tags = "Sessions", summary = "Change a session's working directory",
            description = "Moves the session to another directory: the file tools' base directory, "
                    + "named in the prompt from the next turn on. Body `{\"workingDir\": \"/path\", "
                    + "\"additionalDirs\": [\"/other\"]}`; a null or blank workingDir clears it, an absent "
                    + "additionalDirs keeps the current ones, an empty list clears them. 400 when a "
                    + "directory does not exist or lies outside `mindconnect.tools.working-dir-root`; "
                    + "404 when the session is not the caller's.")
    @PutMapping("/sessions/{sessionId}/working-dir")
    public SessionResponse changeWorkingDir(@PathVariable String sessionId,
                                         @RequestBody Map<String, Object> body,
                                      @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        Object dir = body == null ? null : body.get("workingDir");
        String workingDir = dir == null ? null : dir.toString();
        List<String> additionalDirs = null;
        if (body != null && body.get("additionalDirs") instanceof List<?> raw) {
            additionalDirs = raw.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
        }
        log.info("PUT /api/sessions/{}/working-dir workingDir={} additionalDirs={}", id, workingDir, additionalDirs);
        // Clearing counts as a choice too: it would take the chat out of its own directory.
        workingDirPolicy.requireChoice();
        ManagedSession current = management.getSession(id);
        return answered(management.changeDirectories(current.id(), new SessionDirectories(
                workingDir == null || workingDir.isBlank() ? Optional.empty() : Optional.of(Path.of(workingDir)),
                additionalDirs == null ? current.directories().additionalDirectories()
                        : additionalDirs.stream().filter(each -> !each.isBlank()).map(Path::of).toList())));
    }

    /** The session with the turn underway in it: what a list of sessions shows as busy or waiting. */
    private SessionResponse answered(ManagedSession session) {
        return SessionResponse.of(session, registry.find(TurnService.class)
                .flatMap(turnService -> turnService.findUnfinishedTurn(session.id())));
    }

    @Operation(tags = "Sessions", summary = "Read one of the caller's sessions",
            description = "The session as a list shows it, read anew: also whether the stored agent it was "
                    + "opened on changed since (agentOutdated: AGENT_CHANGED, AGENT_DELETED, or null) and "
                    + "whether the session changed its own copy of the agent (agentChangedInSession). A "
                    + "session keeps the agent's definition as it was when it began. 404 when the session is "
                    + "not the caller's.")
    @GetMapping("/sessions/{sessionId}")
    public SessionResponse getSession(@PathVariable String sessionId, @CurrentUser UserId caller) {
        return answered(management.getSession(accessible(sessionId, caller, AccessAction.READ)));
    }

    @Operation(tags = "Sessions", summary = "List the caller's sessions for an agent",
            description = "With all=true an admin of the namespace gets every user's sessions of the "
                    + "agent; anyone else gets their own, all or not.")
    @GetMapping("/sessions")
    public List<SessionResponse> getSessions(@RequestParam String agentId,
                                              @RequestParam(defaultValue = "false") boolean all,
                                              @CurrentUser UserId caller) {
        log.info("GET /api/sessions agentId={} all={} user={}", agentId, all, caller);
        List<SessionResponse> sessions = sessionAccess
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
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        log.info("POST /api/sessions/{}/chat message=\"{}\"", sessionId,
                message.length() > 80 ? message.substring(0, 80) + "…" : message);
        return streamTurn(id, List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text(message)));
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
                                      @RequestBody ai.mindconnect.agentrest.dto.ChatRequest request,
                                      @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        String message = request.message() == null ? "" : request.message();
        log.info("POST /api/sessions/{}/chat (json) message=\"{}\" parts={}", sessionId,
                message.length() > 80 ? message.substring(0, 80) + "…" : message,
                request.parts() == null ? 0 : request.parts().size());
        List<ai.mindconnect.agent.loop.domain.ContentPart> parts = new java.util.ArrayList<>();
        parts.add(new ai.mindconnect.agent.loop.domain.ContentPart.Text(message));
        for (var part : request.parts() == null ? List.<ai.mindconnect.agentrest.dto.ChatRequest.Part>of()
                : request.parts()) {
            parts.add(toPart(part, caller));
        }
        if (message.isBlank() && parts.size() == 1) {
            throw new IllegalArgumentException("A chat message needs text or at least one part");
        }
        return streamTurn(id, parts);
    }

    /**
     * A file the caller may not read is unknown here, like an id that was
     * never uploaded: sending it to the model would hand its content to the caller.
     */
    private ai.mindconnect.agent.loop.domain.ContentPart toPart(ai.mindconnect.agentrest.dto.ChatRequest.Part part, UserId caller) {
        if (part.fileId() == null || part.fileId().isBlank()) {
            throw new IllegalArgumentException("A part needs a fileId — upload via POST /api/files first");
        }
        ai.mindconnect.filestore.domain.StoredFile stored = fileStore.find(FileId.of(part.fileId()))
                .filter(file -> file.readableBy(caller.value()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown fileId '" + part.fileId()
                        + "' — upload via POST /api/files first"));
        String kind = part.kind() == null ? "" : part.kind().toLowerCase(java.util.Locale.ROOT);
        return switch (kind) {
            case "image" -> new ai.mindconnect.agent.loop.domain.ContentPart.Image(new ai.mindconnect.agent.loop.domain.ContentPart.MediaSource.FileId(stored.id().value()),
                    ai.mindconnect.agent.loop.domain.ContentPart.Image.Detail.AUTO, stored.name());
            case "file", "document" -> new ai.mindconnect.agent.loop.domain.ContentPart.Document(
                    new ai.mindconnect.agent.loop.domain.ContentPart.MediaSource.FileId(stored.id().value()), stored.name());
            default -> throw new IllegalArgumentException(
                    "Unknown part kind '" + part.kind() + "' — use image or file");
        };
    }

    /**
     * Starts the turn and streams it as Server-Sent Events until it ends. A turn
     * that waits for an answer ends the stream with an {@code incomplete}
     * frame; the session's stream carries it on once it is answered.
     */
    private SseEmitter streamTurn(SessionId sessionId, List<ai.mindconnect.agent.loop.domain.ContentPart> parts) {
        // No time limit: a turn takes as long as it takes; the heartbeat notices a client that left.
        SseEmitter emitter = new SseEmitter(0L);
        var following = frameStream.stream(listener -> sessionTurns.submit(sessionId, parts, listener),
                sinkTo(emitter, sessionId));
        heartbeat.keep(emitter, following::close);
        return emitter;
    }

    /** The emitter as where a turn's stream goes; a turn that asks is told with what it waits for. */
    private ai.mindconnect.agentrest.service.TurnFrameStream.Sink sinkTo(SseEmitter emitter, SessionId sessionId) {
        return new ai.mindconnect.agentrest.service.TurnFrameStream.Sink() {
            @Override
            public void frame(TurnFrame frame) {
                sendFrame(emitter, frame);
            }

            @Override
            public void asked(TurnId turnId) {
                sendFrame(emitter, IncompleteFrame.of(turnId.value(), openInterruptions(sessionId)));
            }

            @Override
            public void ended(String error) {
                endStream(emitter, sessionId, error);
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
    public ResponseEntity<Void> cancelChat(@PathVariable String sessionId, @CurrentUser UserId caller) {
        boolean cancelled = sessionTurns.cancel(accessible(sessionId, caller, AccessAction.WRITE));
        log.info("DELETE /api/sessions/{}/chat → cancelled={}", sessionId, cancelled);
        return cancelled ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @Operation(tags = "Sessions", summary = "Attach to the session's event stream",
            description = "The reconnect story: replays every buffered event after afterSeq, "
                    + "then continues live — a running turn's partial answer included. The "
                    + "first frame is {type:'attached'} with the buffer bounds, the live "
                    + "turn (null when idle) and the questions that wait (interruptions); a "
                    + "firstBufferedSeq beyond afterSeq+1 means the replay has a gap and the client "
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
                                    @RequestParam(defaultValue = "0") long afterSeq,
                                    @RequestParam(defaultValue = "true") boolean deltas,
                                    @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        log.info("GET /api/sessions/{}/stream afterSeq={} deltas={}", sessionId, afterSeq, deltas);
        // No time limit: the stream is the session's, not a turn's; the heartbeat notices a client that left.
        SseEmitter emitter = new SseEmitter(0L);

        // The replay runs on the channel's drain thread and could outrun the
        // attached frame below — the latch holds event frames until it is out.
        var attachedSent = new java.util.concurrent.CountDownLatch(1);
        var attachment = frameStream.attach(id, afterSeq, deltas, frame -> {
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
                            openInterruptions(id))),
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

    @Operation(tags = "Sessions", summary = "Load the session's message history")
    @GetMapping("/sessions/{sessionId}/history")
    public List<SessionMessageResponse> getMessages(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        log.info("GET /api/sessions/{}/history", sessionId);
        List<SessionMessageResponse> history = management.getMessages(id).stream()
                .map(SessionMessageResponse::of).toList();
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
            throw new ConflictException(ConflictJson.Code.UNFINISHED_TURN, turnUnderWay.getMessage());
        }
        return ResponseEntity.ok(Map.of(
                "sessionId", sessionId,
                "deletedMessages", deleted));
    }

    @Operation(tags = "Sessions", summary = "Inspect the session's working memory",
            description = "The prompt-assembly view: which messages are live, compressed or "
                    + "truncated, plus token accounting.")
    @GetMapping("/sessions/{sessionId}/memory")
    public WorkingMemoryResponse getWorkingMemory(@PathVariable String sessionId, @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        log.info("GET /api/sessions/{}/memory", sessionId);
        return WorkingMemoryResponse.of(registry.get(MemoryInspection.class).inspect(
                id));
    }

    @Operation(tags = "Sessions", summary = "Compress the session's working memory",
            description = "Summarises older turns to reclaim context window; returns how many "
                    + "messages were compressed.")
    @PostMapping("/sessions/{sessionId}/compress")
    public ResponseEntity<Map<String, Object>> compressMemory(@PathVariable String sessionId,
                                                              @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        log.info("POST /api/sessions/{}/compress", sessionId);
        int compressed = compaction.compact(id);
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
    public List<InterruptionJson> openInterruptions(@PathVariable String sessionId, @CurrentUser UserId caller) {
        List<InterruptionJson> open = openInterruptions(accessible(sessionId, caller, AccessAction.READ));
        log.info("GET /api/sessions/{}/interruptions → {} open", sessionId, open.size());
        return open;
    }

    @Operation(tags = "Sessions", summary = "Answer an interruption",
            description = "The body is a decision on a tool approval — {approved, remember, note}: "
                    + "allow once, allow the tool for the rest of the session, or reject with a note "
                    + "for the model — or a reply in words to every other kind — {text}, which becomes "
                    + "the call's result. No stream: the turn goes on the moment the answer arrives, "
                    + "seen on the session's event stream. The response says what became of the answer "
                    + "({delivered, turns}): 200 when it was delivered; 404 "
                    + "when nothing waits under that id — somebody answered first, the approval time "
                    + "limit rejected the call, its turn has ended, or no such call asked; 409 with "
                    + "the code WRONG_KIND when the question is of the other kind and stays open; 400 "
                    + "for a body that is neither a decision nor a reply, or both.")
    @PostMapping("/sessions/{sessionId}/interruptions/{interruptionId}/answer")
    public ResponseEntity<AnswerDeliveryJson> answerInterruption(@PathVariable String sessionId,
                                                                 @PathVariable String interruptionId,
                                                                 @RequestBody InterruptionAnswerJson answer,
                                                                 @CurrentUser UserId caller) {
        AnswerDeliveryJson delivery = sessionTurns.submitResume(accessible(sessionId, caller, AccessAction.WRITE), answer.answerTo(interruptionId));
        log.info("POST /api/sessions/{}/interruptions/{}/answer → delivered={}",
                sessionId, interruptionId, delivery.delivered());
        return ResponseEntity.status(delivery.delivered() ? HttpStatus.OK : HttpStatus.NOT_FOUND).body(delivery);
    }

    /** What the session tree waits for, as a client draws it. */
    private List<InterruptionJson> openInterruptions(SessionId sessionId) {
        return sessionTurns.open(sessionId).stream()
                .map(InterruptionJson::of)
                .toList();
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
}
