package ai.mindconnect.agent.registry.plugin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The registry sources of the namespace bound now: every {@link RegistrySourceSeed} contributed, in order, then
 * the default where nothing else came in.
 */
final class RegistrySeeding {

    private static final Logger log = LoggerFactory.getLogger(RegistrySeeding.class);

    private RegistrySeeding() {
    }

    static void seed(PluginRegistry registry, String defaultSource) {
        RegistrySourceRepository registrySourceRepository = registry.get(RegistrySourceRepository.class);
        registry.all(RegistrySourceSeed.class).forEach(seed -> seed.seed(registrySourceRepository));
        // Last: the default only where nothing else came in.
        seedDefault(registrySourceRepository, defaultSource);
    }

    /**
     * Adds the configured default registry unless there are sources already. Only ever adds: an
     * operator who deleted it meant to, and a start that puts it back would be a bug report.
     */
    private static void seedDefault(RegistrySourceRepository registrySourceRepository, String defaultSource) {
        if (defaultSource.isBlank()) {
            return;
        }
        try {
            RegistrySource source = RegistrySource.of(defaultSource);
            if (registrySourceRepository.findById(source.id()).isEmpty() && registrySourceRepository.findAll().isEmpty()) {
                registrySourceRepository.save(source);
                log.info("Seeded the default registry {}", source.coordinates());
            }
        } catch (RuntimeException e) {
            log.warn("mindconnect.registry.default-source '{}' is not a registry: {}", defaultSource, e.getMessage());
        }
    }
}
