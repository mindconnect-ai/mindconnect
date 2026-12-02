package ai.mindconnect.agent.protocol.runtime;

import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.TestOnly;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.protocol.Conversation;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.Session;
import ai.mindconnect.agent.protocol.StoredFile;
import ai.mindconnect.agent.protocol.api.AgentResponses;
import ai.mindconnect.agent.protocol.api.Conversations;
import ai.mindconnect.agent.protocol.api.Files;
import ai.mindconnect.agent.protocol.api.ResponseRequest;
import ai.mindconnect.agent.protocol.api.Sessions;
import ai.mindconnect.agent.protocol.api.SubscribeRequest;
import ai.mindconnect.agent.protocol.api.Subscription;
import ai.mindconnect.agent.protocol.event.ResponseEvent;
import ai.mindconnect.agent.protocol.item.ContentPart;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The agent protocol on the runtime: a session is a managed session on a
 * stored agent, a response is one turn of it — or the stretch of a turn
 * between two questions — and a conversation is the messages of a session.
 *
 * <p>Everything is the caller's: a session, a response or a file of somebody
 * else is answered like one that does not exist. Who the caller is, the
 * host says with every call ({@code caller}).
 *
 * <p>A turn that has to ask before it may run a tool ends the response
 * {@code INCOMPLETE} with the questions; the answer — an
 * {@code ApprovalResponse} as the next input — lets the same turn go on as a
 * new response.
 */
public final class AgentRuntimeBackend {

    /** How long a response stays retrievable once its turn has ended. */
    static final Duration KEPT_FOR = Duration.ofHours(1);

    private final PluginRegistry registry;
    private final Supplier<UserId> caller;
    private final FileStore fileStore;
    private final FileAttacher fileAttacher;
    private final Clock clock;
    /** What all views of one backend share: the responses there are, their turns and whose they are. */
    private final Map<String, Kept> responses;

    /** A response as this backend keeps it. */
    private record Kept(ResponseAssembler assembler, TurnId turnId, UserId owner, Instant createdAt) {
    }

    private AgentRuntimeBackend(PluginRegistry registry, Supplier<UserId> caller, FileStore fileStore,
                                FileAttacher fileAttacher, Clock clock, Map<String, Kept> responses) {
        this.registry = registry;
        this.caller = caller;
        this.fileStore = fileStore;
        this.fileAttacher = fileAttacher;
        this.clock = clock;
        this.responses = responses;
    }

    /** @param caller who is calling right now; asked with every call */
    public static AgentRuntimeBackend on(PluginRegistry registry, Supplier<UserId> caller) {
        return new AgentRuntimeBackend(registry, caller, null, null, Clock.systemUTC(), new ConcurrentHashMap<>());
    }

    /** With file support: where an upload is stored, and how a stored file gets to a session. */
    public AgentRuntimeBackend withFiles(FileStore fileStore, FileAttacher fileAttacher) {
        return new AgentRuntimeBackend(registry, caller, fileStore, fileAttacher, clock, responses);
    }

    /** The same backend on another clock, for a test of how long responses are kept. */
    @TestOnly
    AgentRuntimeBackend withClock(Clock other) {
        return new AgentRuntimeBackend(registry, caller, fileStore, fileAttacher, other, responses);
    }

    public UserId currentUser() {
        return caller.get();
    }

    /**
     * The same backend, acting for {@code user} whatever thread calls it — for
     * work that outlives the request it began in, such as a stream.
     */
    public AgentRuntimeBackend actingFor(UserId user) {
        return new AgentRuntimeBackend(registry, () -> user, fileStore, fileAttacher, clock, responses);
    }

    public Sessions sessions() { return sessionsApi; }
    public AgentResponses responses() { return responsesApi; }
    public Conversations conversations() { return conversationsApi; }
    public Files files() { return filesApi; }

    public Session open(String agentName) { return sessionsApi.open(agentName); }
    public Response create(ResponseRequest request) { return responsesApi.create(request); }

    private SessionManagement sessionManagement() {
        return registry.get(SessionManagement.class);
    }

    private static SessionId runtimeId(String sessionId) {
        return SessionId.of(sessionId);
    }

    private Optional<ManagedSession> ownedSession(String sessionId) {
        UserId user = caller.get();
        try {
            return sessionManagement().find(runtimeId(sessionId))
                    .filter(session -> session.isOwnedBy(user));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Drops the responses created before {@code cutoff} whose turn has ended, so the backend does not
     * keep every response of its lifetime in memory. A turn still running keeps its response.
     */
    private void forgetEndedBefore(Instant cutoff) {
        TurnService turnService = registry.get(TurnService.class);
        responses.entrySet().removeIf(entry -> entry.getValue().createdAt().isBefore(cutoff)
                && turnService.find(entry.getValue().turnId()).map(turn -> turn.status().isFinal()).orElse(true));
    }

    private Optional<ResponseAssembler> ownedResponse(String responseId) {
        UserId user = caller.get();
        Kept kept = responseId == null ? null : responses.get(responseId);
        if (kept == null || !user.equals(kept.owner())) {
            return Optional.empty();
        }
        return Optional.of(kept.assembler());
    }

    private String agentNameOf(ManagedSession session) {
        return sessionManagement().agentOf(session.id()).map(AgentDefinition::name).orElse("unknown");
    }

    /** The protocol's conversation of a session: the session itself, under its id. */
    private static String conversationOf(ManagedSession session) {
        return session.id().value();
    }

    private Session toProtocol(ManagedSession session) {
        return new Session(session.id().value(), conversationOf(session), agentNameOf(session), session.createdAt());
    }

    private final Sessions sessionsApi = new Sessions() {

        @Override
        public Session open(String agentName) {
            ManagedAgent agent = registry.get(AgentManagement.class).findByName(agentName)
                    .orElseThrow(() -> new RuntimeBackendException("No agent named '" + agentName + "'"));
            return toProtocol(sessionManagement().openOn(caller.get(), agent.id()));
        }

        @Override
        public Session openOn(String conversationId, String agentName) {
            throw new RuntimeBackendException(
                    "openOn is not supported yet — the runtime binds the conversation "
                            + "when the session is created");
        }

        @Override
        public Optional<Session> get(String sessionId) {
            return ownedSession(sessionId).map(AgentRuntimeBackend.this::toProtocol);
        }
    };

    private final AgentResponses responsesApi = new AgentResponses() {

        @Override
        public Response create(ResponseRequest request) {
            if (!request.clientTools().isEmpty()) {
                throw new RuntimeBackendException("clientTools are not supported by the "
                        + "runtime backend yet — register tools on the agent definition");
            }
            ManagedSession session = ownedSession(request.sessionId()).orElseThrow(() ->
                    new RuntimeBackendException("Unknown session " + request.sessionId()));

            String responseId = "resp_" + UUID.randomUUID();
            AgentDefinition agent = sessionManagement().agentOf(session.id()).orElseThrow(() ->
                    new RuntimeBackendException("Session " + request.sessionId() + " has no agent"));
            ResponseAssembler assembler = new ResponseAssembler(responseId,
                    conversationOf(session), request.sessionId(), agent);
            // Settled: the response has ended, or its own turn stopped to ask.
            CompletableFuture<Void> settled = new CompletableFuture<>();
            AtomicReference<TurnId> own = new AtomicReference<>();
            List<ConversationItem.ApprovalRequest> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
            // Followed before the turn goes on, and from now: a turn that is continued has said things
            // before, and those are in the response that was answered then.
            CompletableFuture<Turn> stopped = new SubscribedStarter(registry.get(SessionService.class),
                    registry.get(TurnService.class)).follow(session.id(), event -> {
                        if (!settled.isDone()) {
                            heard(assembler, own.get(), event, asked);
                        }
                    }, () -> {
                        TurnId turnId = request.input().size() == 1
                                && request.input().get(0) instanceof ConversationItem.ApprovalResponse answer
                                ? answered(session, answer)
                                : submitted(session, prepareInput(request));
                        own.set(turnId);
                        forgetEndedBefore(clock.instant().minus(KEPT_FOR));
                        responses.put(responseId, new Kept(assembler, turnId, caller.get(), clock.instant()));
                        assembler.addMetadata("mc.turnId", turnId.value());
                        return Optional.of(turnId);
                    }).orElseThrow();
            stopped.whenComplete((turn, failure) -> {
                // The response waits for what its turn waits for — its own questions and those of the
                // sub-agents it waits for — not for what a sub-agent in the background asked meanwhile.
                if (turn != null && turn.waitsForAnswer()) {
                    assembler.waitingForApproval(asked.stream()
                            .filter(question -> turn.interruptions().stream()
                                    .anyMatch(open -> open.id().equals(question.requestId())))
                            .toList());
                }
                settled.complete(null);
            });

            if (!request.background()) {
                settled.join();   // the outcome is in the assembler once this settled
            }
            return assembler.snapshot();
        }

        /** A new turn of the session, on its agent as it stands now. */
        private TurnId submitted(ManagedSession session, List<ai.mindconnect.agent.loop.domain.ContentPart> input) {
            return sessionManagement().submitOnCurrentAgent(new TurnRequest(session.id(), input, Map.of()));
        }

        /** The turn that waits for this answer, going on with it. */
        private TurnId answered(ManagedSession session, ConversationItem.ApprovalResponse answer) {
            return registry.get(TurnService.class).answer(session.id(),
                            InterruptionAnswer.approval(answer.requestId(), answer.approved(), false))
                    .orElseThrow(() -> new RuntimeBackendException("No open approval request "
                            + answer.requestId() + " in session " + session.id().value()));
        }

        /** What the turn, or a turn of an agent it called, reports; that it stands still the follow tells. */
        private void heard(ResponseAssembler assembler, TurnId turnId, SessionEvent event,
                           List<ConversationItem.ApprovalRequest> asked) {
            if (event.is(EventType.APPROVAL_REQUESTED)) {
                asked.add(toApprovalRequest(event.as(EventType.APPROVAL_REQUESTED).orElseThrow()));
                return;
            }
            if (event.is(EventType.WAITING)) {
                return;
            }
            if (event.turnId().filter(turnId::equals).isPresent()) {
                assembler.accept(event);
                return;
            }
            // Of a called agent's turn only that it runs and how it ended: the rest is its own business.
            switch (event.event()) {
                case SessionStreamEvent.SubAgentStarted started -> assembler.subAgentStarted(event.turnId().orElseThrow().value(),
                        started.agentName(), event.sessionId().value());
                case SessionStreamEvent.SubAgentDone ended ->
                        assembler.subAgentEnded(event.turnId().orElseThrow().value(), ended.text());
                default -> { }
            }
        }

        @Override
        public Optional<Response> get(String responseId) {
            return ownedResponse(responseId).map(ResponseAssembler::snapshot);
        }

        @Override
        public boolean cancel(String responseId) {
            if (ownedResponse(responseId).isEmpty()) {
                return false;
            }
            TurnId turnId = responses.get(responseId).turnId();
            Optional<Turn> turn = turnId == null ? Optional.empty() : registry.get(TurnService.class).find(turnId);
            if (turn.isEmpty() || turn.get().status().isFinal()) {
                return false;
            }
            registry.get(TurnService.class).cancel(turnId);
            return true;
        }

        @Override
        public Subscription subscribe(SubscribeRequest request, Consumer<ResponseEvent> consumer) {
            ResponseAssembler assembler = ownedResponse(request.responseId()).orElseThrow(() ->
                    new RuntimeBackendException("Unknown response " + request.responseId()));
            // includeChildren: a called agent's turn is folded into the parent's
            // items by the assembler, so there is nothing separate to merge.
            return assembler.subscribe(request.afterSeq(), consumer);
        }

        /**
         * The user's message as a turn's input: its text, and each image as a
         * part of its own. A document does not travel with the message — it is
         * attached to the session, where the agent finds it.
         */
        private List<ai.mindconnect.agent.loop.domain.ContentPart> prepareInput(ResponseRequest request) {
            if (request.input().size() != 1
                    || !(request.input().get(0) instanceof ConversationItem.Message message)) {
                throw new RuntimeBackendException("The runtime backend currently accepts exactly "
                        + "one user message or one approval response as input");
            }
            SessionId sessionId = SessionId.of(request.sessionId());
            StringBuilder text = new StringBuilder();
            List<ai.mindconnect.agent.loop.domain.ContentPart> media = new ArrayList<>();
            for (ContentPart part : message.content()) {
                switch (part) {
                    case ContentPart.Text t -> {
                        if (!text.isEmpty()) text.append("\n");
                        text.append(t.text());
                    }
                    case ContentPart.Document d -> attachDocument(sessionId, d);
                    case ContentPart.Image i -> media.add(ProtocolParts.image(attachImage(sessionId, i)));
                    default -> throw new RuntimeBackendException("Content part not supported by "
                            + "the runtime backend yet: " + part.getClass().getSimpleName());
                }
            }
            if (text.isEmpty() && media.isEmpty()) {
                throw new RuntimeBackendException(
                        "The runtime backend needs a text or image part in the user message");
            }
            List<ai.mindconnect.agent.loop.domain.ContentPart> parts = new ArrayList<>();
            parts.add(new ai.mindconnect.agent.loop.domain.ContentPart.Text(text.toString()));
            parts.addAll(media);
            return List.copyOf(parts);
        }

        private void attachDocument(SessionId sessionId, ContentPart.Document doc) {
            fileAttacher.attach(sessionId, resolve(doc.source(), doc.name()));
        }

        private ai.mindconnect.filestore.domain.StoredFile attachImage(SessionId sessionId, ContentPart.Image image) {
            var stored = resolve(image.source(), inlineImageName(image.source()));
            fileAttacher.attach(sessionId, stored);
            return stored;
        }

        /**
         * A name for an inline image — the session records attachments by
         * name, so two pictures in one conversation must not share one.
         */
        private static String inlineImageName(ContentPart.MediaSource source) {
            String extension = source instanceof ContentPart.MediaSource.Inline in
                    && in.mediaType() != null && in.mediaType().startsWith("image/")
                    ? "." + in.mediaType().substring("image/".length()).replace("jpeg", "jpg")
                    : "";
            return "image-" + UUID.randomUUID().toString().substring(0, 8) + extension;
        }

        /**
         * The stored file behind a media source: looked up (FileId) or stored
         * now (Inline). A file the caller may not read is unknown — attaching
         * it would put its content in front of the caller's model.
         */
        private ai.mindconnect.filestore.domain.StoredFile resolve(ContentPart.MediaSource source, String name) {
            requireFiles();
            UserId user = caller.get();
            return switch (source) {
                case ContentPart.MediaSource.FileId f -> fileStore.find(ai.mindconnect.filestore.domain.FileId.of(f.fileId()))
                        .filter(stored -> stored.readableBy(user == null ? null : user.value()))
                        .orElseThrow(() -> new RuntimeBackendException(
                                "Unknown file id " + f.fileId() + " — upload via files() first"));
                case ContentPart.MediaSource.Inline in -> storeInline(name, in, user);
                case ContentPart.MediaSource.Url u -> throw new RuntimeBackendException(
                        "Url media sources are not supported by the runtime backend yet");
            };
        }

        private ai.mindconnect.filestore.domain.StoredFile storeInline(String name,
                                                                ContentPart.MediaSource.Inline in,
                                                                UserId user) {
            try {
                byte[] bytes = java.util.Base64.getDecoder().decode(in.base64Data());
                return fileStore.save(name, in.mediaType(), new ByteArrayInputStream(bytes), user == null ? null : user.value());
            } catch (Exception e) {
                throw new RuntimeBackendException("Failed to store inline document: " + e.getMessage(), e);
            }
        }
    };

    /** The question a tool call waits on, as the item a client answers. */
    static ConversationItem.ApprovalRequest toApprovalRequest(TurnInterruptionEvent.ApprovalRequested open) {
        return new ConversationItem.ApprovalRequest(open.interruptionId(),
                ConversationItem.ApprovalRequest.TOOL_APPROVAL,
                Map.of("callId", open.interruptionId(), "name", open.toolName(),
                        "arguments", open.arguments()),
                null);
    }

    private final Files filesApi = new Files() {

        @Override
        public StoredFile upload(String filename, String mediaType, byte[] content) {
            requireFiles();
            UserId user = caller.get();
            try {
                var stored = fileStore.save(filename, mediaType, new ByteArrayInputStream(content), user == null ? null : user.value());
                return toProtocolFile(stored);
            } catch (Exception e) {
                throw new RuntimeBackendException("Upload failed: " + e.getMessage(), e);
            }
        }

        /** The caller's file — or one stored before creators were recorded, which anyone may read by id. */
        @Override
        public Optional<StoredFile> get(String fileId) {
            requireFiles();
            UserId user = caller.get();
            return fileStore.find(ai.mindconnect.filestore.domain.FileId.of(fileId))
                    .filter(stored -> stored.readableBy(user == null ? null : user.value()))
                    .map(AgentRuntimeBackend::toProtocolFile);
        }
    };

    private static StoredFile toProtocolFile(ai.mindconnect.filestore.domain.StoredFile stored) {
        return new StoredFile(stored.id().value(), stored.name(), stored.contentType(), stored.size());
    }

    private void requireFiles() {
        if (fileStore == null || fileAttacher == null) {
            throw new RuntimeBackendException("File support is not wired — call "
                    + "withFiles(fileStore, attacher)");
        }
    }

    private final Conversations conversationsApi = new Conversations() {

        @Override
        public Conversation create() {
            throw new RuntimeBackendException("Standalone conversations are not supported yet — "
                    + "the runtime creates the conversation when a session opens");
        }

        /** A conversation is the caller's session of that id: nobody reads another one's. */
        @Override
        public Optional<Conversation> get(String conversationId) {
            return ownedSession(conversationId)
                    .map(session -> new Conversation(conversationOf(session), session.createdAt()));
        }

        @Override
        public ConversationItemRecord append(String conversationId, ConversationItem item) {
            throw new RuntimeBackendException("Direct append is not supported yet — items are "
                    + "appended by runtime turns (native item storage is concept 9)");
        }

        @Override
        public List<ConversationItemRecord> items(String conversationId, long afterSeq, int limit) {
            // Writes the tool calls of an item; nothing else here writes JSON.
            com.fasterxml.jackson.databind.ObjectMapper json = registry.get(JsonMapperFactory.class).create();
            return ownedSession(conversationId).map(session -> sessionManagement().messages(session.id()).stream()
                            .filter(m -> m.sequence() > afterSeq)
                            .limit(limit)
                            .map(m -> toItem(m, json))
                            .toList())
                    .orElse(List.of());
        }

        /** Lossy mapping from a session's messages: the runtime stores messages, not items. */
        private ConversationItemRecord toItem(ManagedMessage stored, com.fasterxml.jackson.databind.ObjectMapper json) {
            TurnMessage m = stored.message();
            String shown = m.metadata().get(SessionStore.COMPRESSED) instanceof String note ? note : m.text();
            ConversationItem item = switch (m.type()) {
                case USER -> ProtocolParts.message(ai.mindconnect.agent.protocol.item.Role.USER, m);
                case ASSISTANT -> ProtocolParts.message(ai.mindconnect.agent.protocol.item.Role.ASSISTANT, m);
                case TOOL_CALL -> new ConversationItem.FunctionCall(stored.id(), "tool_calls",
                        Map.of("_raw", toolCallsJson(m, json)));
                case TOOL_RESULT -> new ConversationItem.FunctionCallOutput(stored.id(), shown, false);
                default -> ConversationItem.Message.assistant(shown);
            };
            return new ConversationItemRecord(stored.id(), stored.sequence(), item);
        }

        /** The calls in the item's shape: {@code {"toolCalls":[{id, name, arguments}]}}. */
        private String toolCallsJson(TurnMessage m, com.fasterxml.jackson.databind.ObjectMapper json) {
            List<Map<String, Object>> calls = m.toolCalls().stream().map(call -> {
                Map<String, Object> entry = new java.util.LinkedHashMap<>();
                entry.put("id", call.callId());
                entry.put("name", call.toolName());
                entry.put("arguments", call.arguments());
                return entry;
            }).toList();
            try {
                return json.writeValueAsString(Map.of("toolCalls", calls));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Tool calls of message " + m.id() + " cannot be written", e);
            }
        }
    };
}
