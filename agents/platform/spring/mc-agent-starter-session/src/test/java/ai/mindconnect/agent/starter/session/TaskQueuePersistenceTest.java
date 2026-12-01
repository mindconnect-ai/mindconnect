package ai.mindconnect.agent.starter.session.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Where the turns' task queue keeps its tasks: in memory whatever the persistence says, on files where
 * {@code mindconnect.task-queue.persistence} — or {@code mindconnect.task-queue.store}, its key of an
 * earlier release — says so; the new key wins where both are set.
 */
class TaskQueuePersistenceTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_queue_stays_in_memory_on_files_unless_it_is_asked_for() {
        assertThat(plugins()).doesNotContain("task-queue-file");
    }

    @Test
    void the_new_key_puts_the_queue_on_files() {
        assertThat(plugins("mindconnect.task-queue.persistence=file")).contains("task-queue-file");
    }

    @Test
    void the_key_of_an_earlier_release_still_puts_the_queue_on_files() {
        assertThat(plugins("mindconnect.task-queue.store=file")).contains("task-queue-file");
    }

    @Test
    void where_both_keys_are_set_the_new_one_wins() {
        assertThat(plugins("mindconnect.task-queue.store=file", "mindconnect.task-queue.persistence=memory"))
                .doesNotContain("task-queue-file");
    }

    private String plugins(String... properties) {
        StringBuilder installed = new StringBuilder();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=file",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .run(context -> installed.append(InstalledPlugins.of(context.getBean(PluginRegistry.class))));
        return installed.toString();
    }
}
