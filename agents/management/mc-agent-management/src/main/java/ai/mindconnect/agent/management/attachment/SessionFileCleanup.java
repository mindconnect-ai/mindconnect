package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.common.file.FileTrees;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Takes away what a deleted session's attachments ({@link SessionAttachmentService}) left behind: its vector store (a
 * stored file's chunks stay while another store lists it), the copies in its uploads directory and in the spool,
 * and its directory once that is empty. The originals in the file store stay: other chats and the Files API may
 * refer to them.
 */
final class SessionFileCleanup implements SessionCleanup {

    private static final Logger log = LoggerFactory.getLogger(SessionFileCleanup.class);

    private final PluginRegistry registry;

    SessionFileCleanup(PluginRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void onDeleted(Session session) {
        vectorStoreService().ifPresent(vectorStoreService -> deleteChatStore(vectorStoreService, session));
        String userId = session.userId() == null ? null : session.userId().value();
        userHome().existingSessionDirOf(userId, session.id().value())
                .ifPresent(dir -> {
                    deleteTree(dir.resolve("uploads"));
                    try {
                        Files.deleteIfExists(dir);
                    } catch (DirectoryNotEmptyException kept) {
                        // The session's directory holds more than its uploads; that stays.
                    } catch (IOException e) {
                        log.warn("Removing the empty directory {} of a deleted session failed: {}", dir, e.getMessage());
                    }
                });
    }

    /**
     * The chat's store goes with it whoever deletes the session — its user, an overseer, the retention sweep — so as
     * the system: the store is its user's alone. The copies spooled for it go too, for a session without a directory
     * of its own.
     */
    private void deleteChatStore(VectorStoreService vectorStoreService, Session session) {
        String storeName = vectorStoreService.chatStoreName(session.id());
        Runnable deleteStore = () -> {
            if (vectorStoreService.findDefinition(storeName).isPresent()) {
                vectorStoreService.deleteDefinition(storeName);
            }
        };
        scopeSupplier().ifPresentOrElse(scope -> scope.runAsSystem(deleteStore), deleteStore);
        deleteTree(VectorStoreUploadSpool.of(registry).directoryOf(storeName));
    }

    private static void deleteTree(Path root) {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return;
        try {
            FileTrees.deleteRecursively(root);
        } catch (IOException e) {
            log.warn("Removing {} of a deleted session failed: {}", root, e.getMessage());
        }
    }

    private Optional<VectorStoreService> vectorStoreService() {
        return registry.find(VectorStoreService.class);
    }

    /** Unconfigured means no session has a directory of its own. */
    private UserHome userHome() {
        return registry.find(UserHome.class).orElseGet(UserHome::none);
    }

    private Optional<ScopeSupplier> scopeSupplier() {
        return registry.find(ScopeSupplier.class);
    }
}
