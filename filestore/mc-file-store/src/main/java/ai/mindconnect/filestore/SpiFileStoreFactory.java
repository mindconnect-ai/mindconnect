package ai.mindconnect.filestore;

import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.port.out.FileStoreBackend;
import ai.mindconnect.filestore.port.out.FileStoreFactory;
import ai.mindconnect.scope.TenantScope;
import java.util.Map;

/**
 * A file store from a {@link FileStoreBackend} found on the classpath, by
 * type name — whatever a further module registers, such as {@code postgres} —
 * opened with the given settings, working in the
 * namespace the scope names per call.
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

    @Override
    public FileStore fileStore() {
        return FileStoreBackend.byType(type)
                .orElseThrow(() -> new IllegalStateException("No file store backend of type '" + type
                        + "' on the classpath"))
                .open(config, scope);
    }
}
