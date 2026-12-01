package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.plugin.Plugin;

import java.util.List;

/**
 * The stores of {@code mindconnect.persistence=postgres}, as the plugins the runtime installs in place
 * of the files — a bean {@code mc-agent-starter-postgres} contributes. This starter names no Postgres
 * class itself, so an application on files carries neither the adapters nor the driver.
 *
 * @param plugins   in the order they are installed
 * @param taskQueue the turns' task queue in the database, installed only where
 *                  {@code mindconnect.task-queue.persistence=postgres} asks for it
 */
public record PostgresStores(List<Plugin> plugins, Plugin taskQueue) {

    public PostgresStores {
        plugins = List.copyOf(plugins);
    }
}
