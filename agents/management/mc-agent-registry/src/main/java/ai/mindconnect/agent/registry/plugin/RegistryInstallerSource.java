package ai.mindconnect.agent.registry.plugin;

import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistryInstaller;

/**
 * The installers a host makes itself, asked once, when the registry service is made — after the
 * runtime is built, so an installer may work on the runtime's services. None where no host says.
 */
@FunctionalInterface
public interface RegistryInstallerSource {

    List<RegistryInstaller> installers();
}
