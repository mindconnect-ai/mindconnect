package ai.mindconnect.agent.starter.session;

import ai.mindconnect.plugin.PluginRegistry;

/**
 * A bean of the application the runtime takes as its own service of {@code type}, in place of the one it
 * would make. Made by a conditional bean of {@link SessionAutoConfiguration}, which Spring wires before the
 * runtime is built, so nothing asks the context for it while the runtime is being built.
 */
record HostBean<T>(Class<T> type, T bean) {

    void provideIn(PluginRegistry registry) {
        registry.provide(type, () -> bean);
    }
}
