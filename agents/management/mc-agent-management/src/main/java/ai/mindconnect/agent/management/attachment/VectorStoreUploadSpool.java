package ai.mindconnect.agent.management.attachment;

import java.nio.file.Path;
import java.util.Optional;

import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Where uploads into a vector store are spooled before they are ingested — those of a chat without a directory of
 * its own among them: {@code vector-store-uploads/<store>} under the tools' base directory, the setting
 * {@code tools.base-dir}. A path a tool is given is relative to that base.
 */
public final class VectorStoreUploadSpool {

    private static final String DIRECTORY = "vector-store-uploads";

    private final Path base;

    /** @param toolsBaseDir the setting {@code tools.base-dir} */
    public VectorStoreUploadSpool(String toolsBaseDir) {
        this.base = Path.of(toolsBaseDir).toAbsolutePath().normalize();
    }

    /** The spool under the base directory the registry's tool settings name; the user's home where none is set. */
    public static VectorStoreUploadSpool of(PluginRegistry registry) {
        return new VectorStoreUploadSpool(registry.find(ToolSettingSource.class)
                .flatMap(settings -> settings.get(ToolEnvironment.DEFAULT_BASE_DIR))
                .filter(dir -> !dir.isBlank())
                .orElseGet(() -> System.getProperty("user.home")));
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
