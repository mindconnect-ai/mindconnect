package ai.mindconnect.agent.starter.extension;

import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Import;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.plugin.ExtensionPlugin;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.springframework.boot.autoconfigure.AutoConfiguration;

import java.util.List;

/**
 * Brings the extensions of an installation onto the class path. Registry, stores, the audit of the
 * classpath and {@link ExtensionService} live in the runtime as an {@link ExtensionPlugin}, because the
 * runtime asks the service while it resolves tools; this starter offers the plugin through
 * {@code ServiceLoader}, so an installation has extensions exactly where it has this starter — not
 * wherever the admin UI brings the extension module along.
 *
 * <p>{@code mindconnect.extensions.strict=true} refuses to start on a jar without a manifest, for an
 * installation that wants nothing on its classpath it has not been told about; the default logs it and starts.
 */
@AutoConfiguration
@Import(ExtensionAutoConfiguration.Exports.class)
public class ExtensionAutoConfiguration {

    /** The runtime's extensions, for the application's own beans; the rest is in {@code RuntimeExports} of the session starter. */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("extensionRegistry", ExtensionRegistry.class),
                    RegistryExport.of("extensionService", ExtensionService.class));
        }
    }
}
