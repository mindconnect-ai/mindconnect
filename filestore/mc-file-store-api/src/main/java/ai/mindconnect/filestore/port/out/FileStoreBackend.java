package ai.mindconnect.filestore.port.out;

import ai.mindconnect.scope.TenantScope;
import java.util.Map;

/**
 * SPI for file-store backends, registered for the {@link java.util.ServiceLoader} and found by type
 * in {@code mc-file-store}. The filesystem store is not one: the runtime builds it with its own
 * mapper factory, which a backend found by the {@code ServiceLoader} has no way to be given.
 */
public interface FileStoreBackend {

    /** Machine name, e.g. {@code "postgres"}. */
    String type();

    /**
     * Opens the store for this backend-specific config (dir, bucket, jdbc url, ...);
     * it works in the namespace {@code scope} names for each call.
     */
    FileStore open(Map<String, String> config, TenantScope scope);
}
