package ai.mindconnect.agent.starter.session;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;

/**
 * Declared as a bean, decides on the starter's {@link ManagementRuntimeBuilder} what plugin beans cannot: which of
 * two plugins of one name is installed ({@code preferPlugin}), which of the installation's own is left out
 * ({@code without}). The starter applies every one, in order, after it added the plugin beans and right before it
 * installs the runtime.
 */
@FunctionalInterface
public interface ManagementRuntimeBuilderCustomizer {

    void customize(ManagementRuntimeBuilder builder);
}
