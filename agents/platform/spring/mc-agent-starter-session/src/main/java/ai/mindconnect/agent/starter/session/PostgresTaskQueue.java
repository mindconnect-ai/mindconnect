package ai.mindconnect.agent.starter.session;

import ai.mindconnect.plugin.Plugin;

/**
 * The turns' task queue in the database, which the runtime installs where
 * {@code mindconnect.task-queue.persistence=postgres} asks for it — a bean {@code mc-agent-starter-postgres}
 * contributes under Postgres persistence, so its absence there means the starter is missing. This starter
 * names no Postgres class itself, so an application on files carries neither
 * the adapters nor the driver; the Postgres stores choose themselves by their {@code PersistenceSetting}.
 */
public record PostgresTaskQueue(Plugin plugin) {
}
