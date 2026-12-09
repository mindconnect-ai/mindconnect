package ai.mindconnect.filestore;

import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.port.out.FileStoreBackend;
import ai.mindconnect.filestore.port.out.FileStoreFactory;
import ai.mindconnect.scope.TenantScope;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * A file store from a {@link FileStoreBackend} that a further module registers for the
 * {@link ServiceLoader}, found by type name (such as {@code postgres}), opened with the given
 * settings and working in the namespace the scope names per call.
 */
public class SpiFileStoreFactory implements FileStoreFactory {

    private final String type;
    private final Map<String, String> config;
    private final TenantScope scope;

    public SpiFileStoreFactory(String type, Map<String, String> config, TenantScope scope) {
        this.type = type;
        this.config = Map.copyOf(config);
        this.scope = scope;
    }

    /** The first backend on the classpath registered under {@code type}. */
    public static Optional<FileStoreBackend> backend(String type) {
        return ServiceLoader.load(FileStoreBackend.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(backend -> backend.type().equals(type))
                .findFirst();
    }

    /** @throws IllegalStateException when no backend of the type is on the classpath */
    @Override
    public FileStore fileStore() {
        return backend(type)
                .orElseThrow(() -> new IllegalStateException("No file store backend of type '" + type
                        + "' on the classpath"))
                .open(config, scope);
    }
}
