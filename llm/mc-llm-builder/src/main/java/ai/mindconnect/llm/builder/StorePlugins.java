package ai.mindconnect.llm.builder;

import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.llm.jackson.LlmJsonPlugin;
import ai.mindconnect.llm.management.adapter.file.plugin.FileLlmConfigPlugin;
import ai.mindconnect.llm.management.adapter.pg.plugin.PgLlmConfigPlugin;
import ai.mindconnect.plugin.Plugin;

import java.util.List;

/**
 * The plugins of the stores on files and in Postgres and the mapper they write with, in a class of
 * their own so that the builder touches the optional modules only when it calls here, after asking
 * whether they are there.
 */
final class StorePlugins {

    private StorePlugins() {
    }

    static List<Plugin> file() {
        return List.of(new JacksonPlugin(), new LlmJsonPlugin(), new FileLlmConfigPlugin());
    }

    static List<Plugin> postgres() {
        return List.of(new JacksonPlugin(), new LlmJsonPlugin(), new PgLlmConfigPlugin());
    }
}
