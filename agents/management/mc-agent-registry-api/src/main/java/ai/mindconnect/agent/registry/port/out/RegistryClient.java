package ai.mindconnect.agent.registry.port.out;

import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryPackage;
import ai.mindconnect.agent.registry.domain.RegistrySource;

/**
 * Reads a registry repository: its index, its files and its package manifests.
 * The port says nothing about GitHub, so a registry may live anywhere.
 */
public interface RegistryClient {

    /**
     * The source's index.
     *
     * @throws ai.mindconnect.agent.registry.domain.RegistryException when the
     *         repository, the ref or the index file cannot be read, or the
     *         index does not parse
     */
    RegistryIndex fetchIndex(RegistrySource source);

    /**
     * One file from the repository, as text.
     *
     * @param path repository-relative, as an entry carries it
     * @throws ai.mindconnect.agent.registry.domain.RegistryException when the
     *         file cannot be read
     */
    String fetchText(RegistrySource source, String path);

    /**
     * The package manifest at {@code path}.
     *
     * <p>Parsed here so the -api module needs no JSON library.
     *
     * @throws ai.mindconnect.agent.registry.domain.RegistryException when the
     *         file cannot be read or does not parse
     */
    RegistryPackage fetchPackage(RegistrySource source, String path);

    /**
     * Refuses a source this client will not read, before it is saved: a host or a token
     * variable the operator did not allow.
     *
     * @param stored the source kept under the same id, or {@code null} for a new one
     * @throws ai.mindconnect.agent.registry.domain.RegistryException naming what the operator
     *         would have to allow
     */
    default void check(RegistrySource source, RegistrySource stored) {
        // Adapters that read from anywhere refuse nothing.
    }

    /**
     * Forgets whatever is cached for this source, so the next read goes to the
     * repository: a registry moves when its owner pushes, not on a schedule
     * this installation knows.
     */
    default void refresh(RegistrySource source) {
        // Adapters without a cache have nothing to forget.
    }
}
