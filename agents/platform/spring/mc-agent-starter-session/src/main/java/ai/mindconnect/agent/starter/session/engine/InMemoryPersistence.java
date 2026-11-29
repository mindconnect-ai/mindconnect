package ai.mindconnect.agent.starter.session.engine;

import java.util.List;

import ai.mindconnect.plugin.Plugin;

/**
 * Everything in memory, gone with the process: what each area keeps where no store plugin says
 * otherwise. Nothing is migrated — the log lasts as long as the process, and there is no earlier data.
 */
final class InMemoryPersistence {

    private InMemoryPersistence() {
    }

    static List<Plugin> plugins() {
        return List.of();
    }
}
