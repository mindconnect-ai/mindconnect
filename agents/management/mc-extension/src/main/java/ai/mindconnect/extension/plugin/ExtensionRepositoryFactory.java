package ai.mindconnect.extension.plugin;

import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;

/**
 * The stores of the extensions' decisions in one place — on files, in a database, in memory — which a
 * store plugin provides and the {@link ExtensionPlugin} serves. Each is asked once, when the runtime
 * first needs it.
 */
public interface ExtensionRepositoryFactory {

    /** A namespace's decisions, routed by the current scope. */
    ExtensionActivationRepository activations();

    /** Which bundled records a namespace got once, so that a deleted one stays deleted. */
    InstalledSeedRepository installedSeeds();

    /** The brands' decisions, installation-wide. */
    BrandActivationRepository brands();
}
