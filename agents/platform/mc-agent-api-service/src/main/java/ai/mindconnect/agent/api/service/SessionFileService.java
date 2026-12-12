package ai.mindconnect.agent.api.service;

import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.common.file.FileTrees;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Attaches stored files to a chat session, for the REST API and the chat UI
 * alike: a copy from the {@link FileStore} into the session's own directory,
 * where the file tools read it, ingestion into the session's store, and the
 * tools to reach both activated on the session, so they survive restarts.
 *
 * <p>Vector stores and the workflow engine are optional in a host
 * application; attach reports a failed {@link AttachResult} (and the other
 * operations throw {@link NotConfiguredException}) when the capability is
 * absent instead of failing the context at startup.
 */
public class SessionFileService {

    private static final Logger log = LoggerFactory.getLogger(SessionFileService.class);

    public record AttachResult(StoredFile file, String store, boolean success, String message) {}

    private final FileStore fileStore;
    private final Supplier<Optional<VectorStoreService>> storesProvider;
    private final Supplier<Optional<ToolActivation>> activationsProvider;
    private final PluginRegistry pluginRegistry;
    private final IngestionWorkflowExecution ingestionWorkflowExecution;
    private final Path spoolBase;
    /** Where a call works — every store call names the namespace. */
    private final ai.mindconnect.common.env.EnvVarResolver environment;
    /** Where a session's own directory is; unconfigured means the spool under the tools base dir. */
    private final ai.mindconnect.agent.management.directory.UserHome userHome;

    /**
     * @param toolsBaseDir where an upload is spooled for a session without a directory of its own:
     *                     {@code mindconnect.tools.base-dir}
     */
    public SessionFileService(FileStore fileStore,
                              Supplier<Optional<VectorStoreService>> storesProvider,
                              Supplier<Optional<ToolActivation>> activationsProvider,
                              PluginRegistry pluginRegistry,
                              IngestionWorkflowExecution ingestionWorkflowExecution,
                              String toolsBaseDir,
                              Supplier<Optional<ai.mindconnect.agent.management.directory.UserHome>> userHome,
                              Supplier<Optional<ai.mindconnect.common.env.EnvVarResolver>> environment) {
        this.environment = environment.get().orElseGet(ai.mindconnect.common.env.EnvVarResolver::system);
        this.fileStore = fileStore;
        this.storesProvider = storesProvider;
        this.activationsProvider = activationsProvider;
        this.pluginRegistry = pluginRegistry;
        this.ingestionWorkflowExecution = ingestionWorkflowExecution;
        this.spoolBase = Path.of(toolsBaseDir).toAbsolutePath().normalize();
        this.userHome = userHome.get().orElseGet(ai.mindconnect.agent.management.directory.UserHome::none);
    }

    private SessionManagement sessions() {
        return pluginRegistry.get(SessionManagement.class);
    }

    /** The copy of an attached file on disk: in the session's uploads directory when there is one. */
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
            copy.map(c -> c.getParent().getParent())
                    .filter(dir -> !reaches(session.directories(), dir))
                    .ifPresent(dir -> {
                        List<Path> additional = new java.util.ArrayList<>(session.directories().additionalDirectories());
                        additional.add(dir);
                        sessions().changeDirectories(session.id(), session.directories().withAdditionalDirectories(additional));
                    });
            return true;
        } catch (IllegalArgumentException unknownSession) {
            return false;
        }
    }

    /** Is the directory the working one or an additional one, or inside one of them? */
    private static boolean reaches(SessionDirectories directories, Path dir) {
        return directories.workingDirectory().filter(dir::startsWith).isPresent()
                || directories.additionalDirectories().stream().anyMatch(dir::startsWith);
    }

    /**
     * What a deleted session's attachments left behind: its vector store (a stored file's chunks stay
     * while another store lists it), the copies in its uploads directory and in the spool, and its
     * directory once that is empty. The originals in the file store stay: other chats and the Files
     * API may refer to them.
     */
    public void deleted(SessionId sessionId, UserId userId) {
        VectorStoreService vectorStoreService = storesProvider.get().orElse(null);
        if (vectorStoreService != null) {
            String storeName = vectorStoreService.chatStoreName(sessionId);
            // The chat's store goes with it whoever deletes the session — its user, an overseer, the retention
            // sweep — so as the system: the store is its user's alone.
            Runnable deleteStore = () -> {
                if (vectorStoreService.findDefinition(storeName).isPresent()) {
                    vectorStoreService.deleteDefinition(storeName);
                }
            };
            pluginRegistry.find(ScopeSupplier.class).ifPresentOrElse(scope -> scope.runAsSystem(deleteStore), deleteStore);
            deleteTree(spoolBase.resolve("vector-store-uploads").resolve(storeName));
        }
        userHome.existingSessionDirOf(userId == null ? null : userId.value(), sessionId.value()).ifPresent(dir -> {
            deleteTree(dir.resolve("uploads"));
            try {
                Files.deleteIfExists(dir);
            } catch (java.nio.file.DirectoryNotEmptyException kept) {
                // The session's directory holds more than its uploads; that stays.
            } catch (java.io.IOException e) {
                log.warn("Removing the empty directory {} of a deleted session failed: {}", dir, e.getMessage());
            }
        });
    }

    private static void deleteTree(Path root) {
        if (!Files.isDirectory(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        try {
            FileTrees.deleteRecursively(root);
        } catch (java.io.IOException e) {
            log.warn("Removing {} of a deleted session failed: {}", root, e.getMessage());
        }
    }

    /** In attach order, images included. */
    public List<SessionAttachment> attachments(SessionId sessionId) {
        return sessions().findSession(sessionId).map(ManagedSession::attachments).orElse(List.of());
    }

    /**
     * The session's indexed files: the attached file's id → its searchable
     * chunks. Older attachments were indexed as documents named by their
     * path; they are matched to the attached file by name. Empty when
     * nothing is indexed.
     */
    public Map<String, Long> listAttachments(SessionId sessionId) {
        VectorStoreService vectorStoreService = storesProvider.get().orElse(null);
        if (vectorStoreService == null) return Map.of();
        String storeName = vectorStoreService.chatStoreName(sessionId);
        try {
            if (vectorStoreService.findDefinition(storeName).isEmpty()) {
                return Map.of();
            }
            List<SessionAttachment> attached = attachments(sessionId);
            Map<String, Long> chunks = new java.util.LinkedHashMap<>();
            for (var entity : vectorStoreService.get(storeName).findIndexedMembers()) {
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

    /** The attached file an entry of the session's store stands for: by id, or for an older entry by name. */
    private static java.util.Optional<SessionAttachment> attachedFileOf(EntityRef ref, List<SessionAttachment> attached) {
        return attached.stream()
                .filter(f -> ref.type().equals(EntityType.FILE)
                        ? f.id().filter(ref.id()::equals).isPresent()
                        : f.name().equals(Path.of(ref.id()).getFileName().toString()))
                .findFirst();
    }

    /**
     * Detaches the file of that name, the one a session holds under it; a file only named has no id. The
     * chunks of a stored file stay in the index for the other chats and stores that list it; the original
     * in the file store is untouched.
     */
    public void deleteAttachment(SessionId sessionId, String name) {
        List<SessionAttachment> attached = attachments(sessionId);
        String fileName = Path.of(name).getFileName().toString();
        VectorStoreService vectorStoreService = storesProvider.get().orElse(null);
        if (vectorStoreService != null && vectorStoreService.findDefinition(vectorStoreService.chatStoreName(sessionId)).isPresent()) {
            VectorStore store = vectorStoreService.get(vectorStoreService.chatStoreName(sessionId));
            for (EntityRef ref : store.members()) {
                boolean match = attachedFileOf(ref, attached).map(f -> f.name().equals(fileName)).orElse(false);
                if (!match) continue;
                store.removeMember(ref);
                // An older copy spooled under the tools base dir carries its
                // directory in the id; a bare name is a copy in the session's
                // directory, removed below, never a file of that name in the base dir.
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
        sessions().findSession(sessionId).ifPresent(session -> uploadsDir(session).ifPresent(dir -> {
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
        ToolActivation toolActivation = activationsProvider.get().orElse(null);
        if (toolActivation != null) {
            toolActivation.activate(sessionId,
                    List.of(AttachmentPlugin.VIEW_TOOL));
        }
    }

    /**
     * The copy on disk is only reachable with the file tools, so the prompt's
     * "open it by that path" is advice the agent can follow.
     */
    private void activateFileTools(SessionId sessionId) {
        ToolActivation toolActivation = activationsProvider.get().orElse(null);
        if (toolActivation != null) {
            toolActivation.activate(sessionId, List.of("file_read", "file_list"));
        }
    }

    /**
     * Stores the content as the caller's file and attaches it to the session ({@link #attach}): an
     * upload of the chat and of the REST API alike.
     */
    public AttachResult upload(SessionId sessionId, String name, String contentType, InputStream content,
                               UserId owner) throws java.io.IOException {
        return attach(sessionId, fileStore.save(name, contentType, content, owner.value()));
    }

    /**
     * What a message says: its text, then the stored files sent with it as parts ({@link #partOf}).
     *
     * @throws IllegalArgumentException for a message without text and without a file
     */
    public List<ContentPart> message(String text, List<ContentPart> files) {
        String said = text == null ? "" : text;
        if (said.isBlank() && files.isEmpty()) {
            throw new IllegalArgumentException("A chat message needs text or at least one part");
        }
        List<ContentPart> parts = new java.util.ArrayList<>();
        parts.add(new ContentPart.Text(said));
        parts.addAll(files);
        return parts;
    }

    /**
     * A stored file as a part of a message: {@code image} for the picture, {@code file} (or
     * {@code document}) for the document. A file the caller may not read is unknown here, like an id
     * that was never uploaded: sending it to the model would hand its content to the caller.
     *
     * @throws IllegalArgumentException for no id, an unknown or unreadable file, or another kind
     */
    public ContentPart partOf(String fileId, String kind, UserId caller) {
        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException("A part needs a fileId — upload via POST /api/files first");
        }
        StoredFile stored = fileStore.find(FileId.of(fileId)).filter(file -> file.readableBy(caller.value()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown fileId '" + fileId
                        + "' — upload via POST /api/files first"));
        ContentPart.MediaSource source = new ContentPart.MediaSource.FileId(stored.id().value());
        return switch (kind == null ? "" : kind.toLowerCase(java.util.Locale.ROOT)) {
            case "image" -> new ContentPart.Image(source, ContentPart.Image.Detail.AUTO, stored.name());
            case "file", "document" -> new ContentPart.Document(source, stored.name());
            default -> throw new IllegalArgumentException("Unknown part kind '" + kind + "' — use image or file");
        };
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
        var sessionOpt = sessions().findSession(sessionId);
        if (sessionOpt.isEmpty()) {
            return new AttachResult(stored, null, false, stored.name() + ": unknown session " + sessionId);
        }
        var session = sessionOpt.get();
        if (attached.isImage()) {
            // Not indexed: it goes to the model with the next message. It is
            // still copied, so the file tools can reach it by path; a failed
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
        VectorStoreService vectorStoreService = storesProvider.get().orElse(null);
        if (vectorStoreService == null) {
            return new AttachResult(stored, null, false,
                    stored.name() + ": vector stores are not configured in this application.");
        }
        // The store is the chat's user's: the vector tools reach it only on that user's behalf.
        VectorStore store = vectorStoreService.getOrCreateChatStore(sessionId, Optional.ofNullable(session.userId()));
        String storeName = store.name();
        Optional<String> ingestionWorkflow = store.definition().ingestionWorkflow();
        // The stored file is one entity, whichever chats it is attached to: indexed
        // once, then only listed in the next chat's store.
        EntityRef ref = EntityRef.file(stored.id().value());

        // A copy this attach puts down goes again when the attach fails: the chat lists no file
        // then, so nothing would ever take the copy away.
        boolean copiedBefore = uploadsDir(session).map(dir -> Files.exists(dir.resolve(stored.name()))).orElse(false);
        java.util.Optional<Path> copy = java.util.Optional.empty();
        try {
            copy = copyIntoUploads(session, stored);
            if (copy.isPresent()) {
                attached = attached.withPath(copy.get().toString());
            }
            // Chunked as vector_ingest_file chunks; a stored file never changes, so it is cut and
            // embedded again only when the chunker does.
            boolean direct = ingestionWorkflow.isEmpty();
            if (direct ? store.isIngested(ref) : store.isIndexed(ref)) {
                store.addMember(ref);
            } else if (direct) {
                String text;
                try (InputStream content = fileStore.content(stored.id())) {
                    text = new String(content.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
                store.ingest(ref, stored.name(), text);
            } else {
                // The store's template is the authority: its workflow is read whoever uploads.
                WorkflowData workflow;
                try {
                    workflow = ingestionWorkflowExecution.workflow(ingestionWorkflow.get());
                } catch (NotConfiguredException e) {
                    discardCopy(copy, copiedBefore);
                    return new AttachResult(stored, storeName, false,
                            stored.name() + ": the workflow engine is not configured in this application.");
                }
                var executor = new WorkflowExecutorService(SpiWorkflowContextFactory.create(
                        pluginRegistry.get(JsonMapperFactory.class)))
                        .withEnvironment(environment.shared()::asMap);
                WorkflowResult result;
                // The tool steps run on behalf of this chat's user and session, the
                // calls its upload store accepts, with paths relative to the session's
                // directory, so uploads/<name> also holds on an environment server.
                if (copy.isPresent()) {
                    Path sessionDir = copy.get().getParent().getParent();
                    String file = sessionDir.relativize(copy.get()).toString().replace('\\', '/');
                    ToolCallScope scope = ToolCallScope.ofSession(session.userId(), sessionId, ai.mindconnect.agent.loop.domain.SessionDirectories.of(sessionDir));
                    result = executor.executeWorkflow(workflow,
                            Map.of("file", file, "store", storeName, "file_id", stored.id().value()),
                            Map.of(ToolCallScope.class.getName(), scope,
                                    WorkflowContext.STORED_WORKFLOW_ID, ingestionWorkflow.get()));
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
                                    ToolCallScope.ofSession(session.userId(), sessionId),
                                    WorkflowContext.STORED_WORKFLOW_ID, ingestionWorkflow.get()));
                }
                if (!result.isSuccess()) {
                    discardCopy(copy, copiedBefore);
                    return new AttachResult(stored, storeName, false,
                            stored.name() + ": ingestion failed — " + result.failureMessage());
                }
            }
            ToolActivation toolActivation = activationsProvider.get().orElse(null);
            if (toolActivation != null) {
                toolActivation.activate(sessionId, List.of("vector_search"));
            }
            if (copy.isPresent()) activateFileTools(sessionId);
            if (attached.isPdf()) activateViewer(sessionId);
            // The prompt announces the file, so the session's directory becomes an
            // additional one: the path the prompt names must be one the tools may open.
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
