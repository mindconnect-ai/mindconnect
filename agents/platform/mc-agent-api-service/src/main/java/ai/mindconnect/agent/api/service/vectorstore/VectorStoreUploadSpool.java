package ai.mindconnect.agent.api.service.vectorstore;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Where uploads into a vector store are spooled before they are ingested — those of a chat without a directory of
 * its own among them: {@code vector-store-uploads/<store>} under {@code mindconnect.tools.base-dir}. A path a tool
 * is given is relative to that base.
 */
public final class VectorStoreUploadSpool {

    private static final String DIRECTORY = "vector-store-uploads";

    private final Path base;

    /** @param toolsBaseDir {@code mindconnect.tools.base-dir} */
    public VectorStoreUploadSpool(String toolsBaseDir) {
        this.base = Path.of(toolsBaseDir).toAbsolutePath().normalize();
    }

    /** The store's directory; a character a directory name should not hold becomes {@code -}. */
    public Path directoryOf(String storeName) {
        return base.resolve(DIRECTORY).resolve(storeName.replaceAll("[^A-Za-z0-9._-]", "-"));
    }

    /** The path as a tool is given it: relative to the base. */
    public String relativePath(Path spooled) {
        return base.relativize(spooled).toString();
    }

    /** The spooled file an entry stands for whose id is such a relative path, as an older chat attach made one. */
    public Optional<Path> spooledFileOf(String entityId) {
        Path spooled = base.resolve(entityId).normalize();
        return entityId.startsWith(DIRECTORY + "/") && spooled.startsWith(base) ? Optional.of(spooled)
                : Optional.empty();
    }
}
