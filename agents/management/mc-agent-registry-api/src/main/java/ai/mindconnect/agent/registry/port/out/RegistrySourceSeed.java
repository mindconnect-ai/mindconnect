package ai.mindconnect.agent.registry.port.out;

/**
 * Adds what a namespace starts with to its registry sources — the bundled registries, the configured
 * default, what an earlier store kept — the first time the namespace is used. Only ever adds: a source
 * an operator deleted was meant to go.
 */
@FunctionalInterface
public interface RegistrySourceSeed {

    /** Adds to the sources of the namespace the call works in. */
    void seed(RegistrySourceRepository registrySourceRepository);
}
