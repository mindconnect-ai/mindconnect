package ai.mindconnect.agent.starter.extension;

import ai.mindconnect.extension.plugin.ExtensionPlugin;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.springframework.boot.autoconfigure.AutoConfiguration;

/**
 * Brings the extensions of an installation onto the class path. Registry, stores, the audit of the
 * classpath and {@link ExtensionService} live in the runtime as an {@link ExtensionPlugin}, because the
 * runtime asks the service while it resolves tools. The store modules this starter brings, mc-extension-file
 * and mc-extension-pg, offer the plugin through {@code ServiceLoader}, so an installation has extensions
 * where it has one of them — not wherever the admin UI brings the extension module along — and a host
 * without Spring gets them the same way.
 *
 * <p>{@code mindconnect.extensions.strict=true} refuses to start on a jar without a manifest, for an
 * installation that wants nothing on its classpath it has not been told about; the default logs it and starts.
 */
@AutoConfiguration
public class ExtensionAutoConfiguration {
}
