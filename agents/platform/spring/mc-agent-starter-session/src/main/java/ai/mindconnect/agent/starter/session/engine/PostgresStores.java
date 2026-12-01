package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.plugin.Plugin;

import java.util.List;

/**
 * The stores of {@code mindconnect.persistence=postgres}, as the plugins the runtime installs in place
 * of the files — a bean {@code mc-agent-starter-postgres} contributes. This starter names no Postgres
 * class itself, so an application on files carries neither the adapters nor the driver.
 *
 * @param plugins in the order they are installed
 */
public record PostgresStores(List<Plugin> plugins) {

    public PostgresStores {
        plugins = List.copyOf(plugins);
    }
}
