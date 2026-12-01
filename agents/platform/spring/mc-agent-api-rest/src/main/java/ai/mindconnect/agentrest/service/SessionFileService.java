package ai.mindconnect.agentrest.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.domain.SessionDirectories;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.vectorstore.embedding.EntityRef;
import ai.mindconnect.vectorstore.embedding.EntityType;
import ai.mindconnect.vectorstore.tools.DirectIngestion;
import ai.mindconnect.vectorstore.tools.VectorStore;
import ai.mindconnect.vectorstore.tools.VectorStoreInstance;
import ai.mindconnect.vectorstore.tools.VectorStoreTemplate;
import ai.mindconnect.vectorstore.tools.VectorStores;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Attaches a stored file to a chat session — the one code path shared by the
 * external REST endpoint and the chat UI: ensure the {@code chat-uploads}
 * template, open the session's SESSION-scoped store, put a copy of the
 * content from the {@link FileStore} (backend-agnostic) into the session's
 * own directory — where the file tools read it — run the template's
 * ingestion workflow in the session's scope, and activate
 * {@code vector_search}, {@code file_read} and {@code file_list} for the
 * session — persisted on the session, so the agent keeps the tools across
 * restarts. Without a users' home the copy goes under the tools base dir, as
 * it always did.
 *
 * <p>Vector stores and the workflow engine are optional in a host
 * application; attach reports a failed {@link AttachResult} (and the other
 * operations throw {@link NotConfiguredException}) when the capability is
 * absent instead of failing the context at startup.
 */
@Service
public class SessionFileService {

    private static final Logger log = LoggerFactory.getLogger(SessionFileService.class);

    public static final String CHAT_UPLOADS_TEMPLATE = "chat-uploads";

    public record AttachResult(StoredFile file, String store, boolean success, String message) {}

    private final FileStore fileStore;
    private final ObjectProvider<VectorStores> storesProvider;
    private final ObjectProvider<ToolActivation> activationsProvider;
    private final PluginRegistry pluginRegistry;
    private final ObjectProvider<WorkflowDataRepository> workflowsProvider;
    private final Path spoolBase;
    /** Where a call works — every store call names the namespace. */
    private final ai.mindconnect.common.env.EnvVarResolver environment;
    /** Where a session's own directory is; unconfigured means the spool under the tools base dir. */
    private final ai.mindconnect.agent.management.directory.UserHome userHome;

    public SessionFileService(FileStore fileStore,
                              ObjectProvider<VectorStores> storesProvider,
                              ObjectProvider<ToolActivation> activationsProvider,
                              PluginRegistry pluginRegistry,
                              ObjectProvider<WorkflowDataRepository> workflowsProvider,
                              @Value("${mindconnect.tools.base-dir:#{systemProperties['user.home']}}") String toolsBaseDir,
                              ObjectProvider<ai.mindconnect.agent.management.directory.UserHome> userHome,
                              ObjectProvider<ai.mindconnect.common.env.EnvVarResolver> environment) {
        this.environment = environment.getIfAvailable(ai.mindconnect.common.env.EnvVarResolver::system);
        this.fileStore = fileStore;
        this.storesProvider = storesProvider;
        this.activationsProvider = activationsProvider;
        this.pluginRegistry = pluginRegistry;
        this.workflowsProvider = workflowsProvider;
        this.spoolBase = Path.of(toolsBaseDir).toAbsolutePath().normalize();
        this.userHome = userHome.getIfAvailable(ai.mindconnect.agent.management.directory.UserHome::none);
    }

    /** The copy of an attached file on disk: in the session's uploads directory when there is one. */
    private SessionManagement sessions() {
        return pluginRegistry.get(SessionManagement.class);
    }

    private java.util.Optional<Path> uploadsDir(ManagedSession session) {
        return userHome.uploadsDirOf(session.userId().value(), session.id().value());
    }

    /**
     * Puts the content next to the session's other uploads and answers where
     * it landed — empty when the session has no directory of its own. Every
     * attached file goes through here, images included: whatever the model
     * does with a file, the file tools can open it by that path.
     */
    private java.util.Optional<Path> copyIntoUploads(ManagedSession session, StoredFile stored) throws java.io.IOException {
        java.util.Optional<Path> target = uploadsDir(session).map(dir -> dir.resolve(stored.name()));
        if (target.isPresent()) {
            try (InputStream content = fileStore.content(stored.id())) {
                Files.copy(content, target.get(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target;
    }

    /** Takes away the copy a failed attach put down; one an earlier attach made stays. */
    private void discardCopy(java.util.Optional<Path> copy, boolean copiedBefore) {
        if (copiedBefore) {
            return;
        }
        copy.ifPresent(c -> {
            try {
                Files.deleteIfExists(c);
            } catch (java.io.IOException e) {
                log.warn("Removing the copy {} of a failed attach failed: {}", c, e.getMessage());
            }
        });
    }

    /**
     * Records the file on the session and, when the copy landed in the
     * session's own directory, that directory as an additional one — the
     * system prompt names the copy's path, so the file tools must be allowed
     * to open it. False when the session is gone.
     */
    private boolean record(SessionId sessionId, SessionAttachment attached, java.util.Optional<Path> copy) {
        try {
            ManagedSession session = sessions().attachFile(sessionId, attached);
            copy.map(c -> c.getParent().getParent().toString())
                    .filter(dir -> !reaches(session.directories(), Path.of(dir)))
                    .ifPresent(dir -> {
                        List<String> additional = new java.util.ArrayList<>(session.directories().additional());
                        additional.add(dir);
                        sessions().changeDirectories(session.id(),
                                new SessionDirectories(session.directories().working(), additional));
                    });
            return true;
        } catch (IllegalArgumentException unknownSession) {
            return false;
        }
    }

    /** Is the directory the working one or an additional one, or inside one of them? */
    private static boolean reaches(SessionDirectories directories, Path dir) {
        return (directories.working() != null && dir.startsWith(Path.of(directories.working())))
                || directories.additional().stream().anyMatch(held -> dir.startsWith(Path.of(held)));
    }

    /**
     * The files attached to the session, in attach order — the session's own
     * record, images included. {@link #listAttachments} adds the searchable
     * chunks each ingested file produced.
     */
    public List<SessionAttachment> attachments(SessionId sessionId) {
        return sessions().find(sessionId).map(ManagedSession::attachments).orElse(List.of());
    }

    /**
     * The session's indexed files: the attached file's id → its searchable
     * chunks. Files attached before 0.9 were indexed as documents named by
     * their path; they are matched to the attached file by name. Empty when
     * nothing is indexed.
     */
    public Map<String, Long> listAttachments(SessionId sessionId) {
        VectorStores stores = storesProvider.getIfAvailable();
        if (stores == null) return Map.of();
        String storeName = "session-" + sessionId.value();
        try {
            if (stores.registry().instance(storeName).isEmpty()) {
                return Map.of();
            }
            List<SessionAttachment> attached = attachments(sessionId);
            Map<String, Long> chunks = new java.util.LinkedHashMap<>();
            for (var entity : stores.store(storeName).entities()) {
                String fileId = attachedFileOf(entity.ref(), attached).flatMap(SessionAttachment::id).orElse(entity.ref().id());
                chunks.merge(fileId, entity.chunks(), Long::sum);
            }
            return chunks;
        } catch (RuntimeException e) {
            // Store unreadable — report "no attachments" rather than break the chat,
            // but say so: an empty list alone looks like data that was never there.
            log.warn("Vector store {} is unreadable, listing no attachments: {}", storeName, e.getMessage());
        }
        return Map.of();
    }

    /** The attached file an entry of the session's store stands for: by id, or — from before 0.9 — by name. */
    private static java.util.Optional<SessionAttachment> attachedFileOf(EntityRef ref, List<SessionAttachment> attached) {
        return attached.stream()
                .filter(f -> ref.type().equals(EntityType.FILE)
                        ? f.id().filter(ref.id()::equals).isPresent()
                        : f.name().equals(Path.of(ref.id()).getFileName().toString()))
                .findFirst();
    }

    /**
     * Detaches a file from the chat, named by its file id or its file name. It
     * leaves the session's vector store — the chunks of a stored file stay in
     * the index for the other chats and stores that list it — and the copy in
     * the session's directory goes with it; an image, never indexed, loses that
     * copy and its entry on the session. The original in the file store is
     * untouched.
     */
    public void deleteAttachment(SessionId sessionId, String fileIdOrName) {
        List<SessionAttachment> attached = attachments(sessionId);
        String fileName = attached.stream().filter(f -> f.id().filter(fileIdOrName::equals).isPresent()).map(SessionAttachment::name)
                .findFirst().orElse(Path.of(fileIdOrName).getFileName().toString());
        VectorStores stores = storesProvider.getIfAvailable();
        String storeName = "session-" + sessionId.value();
        if (stores != null && stores.registry().instance(storeName).isPresent()) {
            VectorStore store = stores.store(storeName);
            for (EntityRef ref : store.members()) {
                boolean match = ref.id().equals(fileIdOrName)
                        || attachedFileOf(ref, attached).map(f -> f.name().equals(fileName)).orElse(false);
                if (!match) continue;
                store.remove(ref);
                // A copy spooled under the tools base dir before 0.9 carries its
                // directory in the id; a bare name is a copy in the session's
                // directory, removed below — never a file of that name in the base dir.
                Path spooled = spoolBase.resolve(ref.id()).normalize();
                if (ref.id().startsWith("vector-store-uploads/") && spooled.startsWith(spoolBase)) {
                    try {
                        Files.deleteIfExists(spooled);
                    } catch (java.io.IOException ignored) {
                        // The entry is gone; a stale spool file is harmless.
                    }
                }
            }
        }
        sessions().find(sessionId).ifPresent(session -> uploadsDir(session).ifPresent(dir -> {
            try {
                Files.deleteIfExists(dir.resolve(fileName));
            } catch (java.io.IOException ignored) {
                // The record and the entry are gone; a stale copy is harmless.
            }
        }));
        sessions().detachFile(sessionId, fileName);
    }

    /**
     * A file the model may read inline is shown with the next message only;
     * afterwards the model asks for it again through {@code view_attachment}
     * — activated for the session, like {@code vector_search} on ingest.
     */
    private void activateViewer(SessionId sessionId) {
        ToolActivation toolActivation = activationsProvider.getIfAvailable();
        if (toolActivation != null) {
            toolActivation.activate(sessionId,
                    List.of("view_attachment"));
        }
    }

    /**
     * The copy on disk is only reachable if the agent has the tools to reach
     * it. An agent that finds its tools by searching would have to search
     * first, while {@code vector_search} sits right in front of it from the
     * ingest — so an upload activates the two file tools with it, and the
     * prompt's "open it by that path" is advice the agent can follow.
     */
    private void activateFileTools(SessionId sessionId) {
        ToolActivation toolActivation = activationsProvider.getIfAvailable();
        if (toolActivation != null) {
            toolActivation.activate(sessionId, List.of("file_read", "file_list"));
        }
    }

    /**
     * Attaches a stored file to the session: every file is copied into the
     * session's directory, and everything but an image is also ingested into
     * its vector store. A failure comes back as the result — the chat shows it as
     * a toast — and is logged, since the toast is gone once it fades.
     */
    public AttachResult attach(SessionId sessionId, StoredFile stored) {
        AttachResult result = ingest(sessionId, stored);
        if (!result.success()) {
            log.warn("Attaching '{}' to session {} failed: {}", stored.name(), sessionId.value(), result.message());
        }
        return result;
    }

    private AttachResult ingest(SessionId sessionId, StoredFile stored) {
        SessionAttachment attached = new SessionAttachment(Optional.of(stored.id().value()), stored.name(),
                Optional.ofNullable(stored.contentType()), stored.size(), Optional.empty());
        var sessionOpt = sessions().find(sessionId);
        if (sessionOpt.isEmpty()) {
            return new AttachResult(stored, null, false, stored.name() + ": unknown session " + sessionId);
        }
        var session = sessionOpt.get();
        if (attached.isImage()) {
            // An image is not text to index: it goes to the model with the
            // next message as an image part — or as that part's placeholder
            // when the model does not read images. It is still a file the
            // user put in this chat, so it is copied into the session's
            // uploads directory like any other: the file tools list it, and
            // an agent that writes code can point at it by path. A failed
            // copy costs the path, not the attachment.
            java.util.Optional<Path> copy = java.util.Optional.empty();
            try {
                copy = copyIntoUploads(session, stored);
            } catch (Exception e) {
                log.warn("Copying image '{}' into the directory of session {} failed, attaching it without a path: {}",
                        stored.name(), sessionId.value(), e.getMessage());
            }
            final SessionAttachment bare = attached;
            SessionAttachment image = copy.map(c -> bare.withPath(c.toString())).orElse(bare);
            if (!record(sessionId, image, copy)) {
                return new AttachResult(stored, null, false, stored.name() + ": unknown session " + sessionId);
            }
            activateViewer(sessionId);
            if (copy.isPresent()) activateFileTools(sessionId);
            return new AttachResult(stored, null, true,
                    stored.name() + " attached — it goes to the model with your next message.");
        }
        VectorStores stores = storesProvider.getIfAvailable();
        if (stores == null) {
            return new AttachResult(stored, null, false,
                    stored.name() + ": vector stores are not configured in this application.");
        }
        String storeName = "session-" + sessionId.value();
        VectorStoreTemplate template = stores.template(CHAT_UPLOADS_TEMPLATE).orElseGet(() -> {
            VectorStoreTemplate created = new VectorStoreTemplate(CHAT_UPLOADS_TEMPLATE, "embeddings", "file-ingestion",
                    Map.of("description", "Per-chat-session upload stores (auto-created)"));
            stores.registry().saveTemplate(created);
            return created;
        });
        // The store is the chat's user's: the vector tools reach it only on that user's behalf.
        VectorStore store = stores.open(storeName, template.name(), VectorStoreInstance.Scope.SESSION,
                sessionId.value(), session.userId() == null ? null : session.userId().value());
        VectorStoreInstance instance = store.settings();
        // The stored file is one entity, whichever chats it is attached to: indexed
        // once, then only listed in the next chat's store.
        EntityRef ref = EntityRef.file(stored.id().value());

        // A copy this attach puts down goes again when the attach fails: the chat lists no file
        // then, so nothing would ever take the copy away.
        boolean copiedBefore = uploadsDir(session).map(dir -> Files.exists(dir.resolve(stored.name()))).orElse(false);
        java.util.Optional<Path> copy = java.util.Optional.empty();
        try {
            // A copy in the session's own directory: the file tools read it
            // there, and the ingestion workflow below runs against it.
            copy = copyIntoUploads(session, stored);
            if (copy.isPresent()) {
                attached = attached.withPath(copy.get().toString());
            }
            if (store.indexed(ref)) {
                store.add(ref);
            } else if (instance.ingestionWorkflow() == null || instance.ingestionWorkflow().isBlank()) {
                // No workflow on the template: the built-in default ingestion —
                // OpenAI-style 800/400-token chunking straight from the stream.
                String text;
                try (InputStream content = fileStore.content(stored.id())) {
                    text = new String(content.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
                DirectIngestion.ingest(store, ref, session.userId(), "1", stored.name(), text);
            } else {
                WorkflowDataRepository workflowDataRepository = workflowsProvider.getIfAvailable();
                if (workflowDataRepository == null) {
                    discardCopy(copy, copiedBefore);
                    return new AttachResult(stored, storeName, false,
                            stored.name() + ": the workflow engine is not configured in this application.");
                }
                var workflow = workflowDataRepository.findById(instance.ingestionWorkflow()).orElseThrow(() ->
                        new IllegalStateException("Ingestion workflow '" + instance.ingestionWorkflow()
                                + "' not found"));
                var executor = new WorkflowExecutorService(SpiWorkflowContextFactory.create(
                        pluginRegistry.get(JsonMapperFactory.class)))
                        .withEnvironment(environment.shared()::asMap);
                WorkflowResult result;
                // The workflow's tool steps run on behalf of this chat's user and
                // session — the calls its upload store accepts — and resolve their
                // paths in the session's own directory, the file as uploads/<name>. That
                // is the same file here and in a workspace on an environment server,
                // where the tools read the uploads copied to /workspace/uploads.
                if (copy.isPresent()) {
                    Path sessionDir = copy.get().getParent().getParent();
                    String file = sessionDir.relativize(copy.get()).toString().replace('\\', '/');
                    ToolCallScope scope = ToolCallScope.ofSession(session.userId(), sessionId, sessionDir.toString());
                    result = executor.executeWorkflow(workflow,
                            Map.of("file", file, "store", storeName, "file_id", stored.id().value()),
                            Map.of(ToolCallScope.class.getName(), scope));
                } else {
                    Path dir = spoolBase.resolve("vector-store-uploads").resolve(storeName);
                    Files.createDirectories(dir);
                    Path target = dir.resolve(stored.name());
                    try (InputStream content = fileStore.content(stored.id())) {
                        Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                    result = executor.executeWorkflow(workflow,
                            Map.of("file", spoolBase.relativize(target).toString(), "store", storeName,
                                    "file_id", stored.id().value()),
                            Map.of(ToolCallScope.class.getName(),
                                    new ToolCallScope(session.userId(), sessionId, null)));
                }
                if (!result.isSuccess()) {
                    discardCopy(copy, copiedBefore);
                    return new AttachResult(stored, storeName, false,
                            stored.name() + ": ingestion failed — " + result.failureMessage());
                }
            }
            // The agent gets vector_search in this session from the next round
            // on (persisted on the session), defaulting to exactly this store.
            ToolActivation toolActivation = activationsProvider.getIfAvailable();
            if (toolActivation != null) {
                toolActivation.activate(sessionId, List.of("vector_search"));
            }
            if (copy.isPresent()) activateFileTools(sessionId);
            if (attached.isPdf()) activateViewer(sessionId);
            // Announce the file in the system prompt (rendered fresh each
            // round) so the model reaches for it at all — and give the session
            // its own directory (the uploads' parent) as an additional one, so
            // the path the prompt names is a path the file tools may open.
            record(sessionId, attached, copy);
            return new AttachResult(stored, storeName, true,
                    stored.name() + " attached — the agent can now search it.");
        } catch (Exception e) {
            log.debug("Attaching '{}' to session {} threw", stored.name(), sessionId.value(), e);
            discardCopy(copy, copiedBefore);
            return new AttachResult(stored, storeName, false,
                    stored.name() + ": " + e.getMessage());
        }
    }
}
