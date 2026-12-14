package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * Where the turns' task queue keeps its tasks: in memory whatever the persistence says, on files where
 * {@code mindconnect.task-queue.persistence} — or {@code mindconnect.task-queue.store}, its key of an
 * earlier release — says so; the new key wins where both are set. A queue in Postgres needs Postgres
 * persistence and mc-agent-starter-postgres, which is not on this class path; where both are there the
 * queue in the database chooses itself, see the starter's {@code PostgresTaskQueueTest}. Whichever it is,
 * it is closed with the application.
 */
class TaskQueuePersistenceTest {

    @TempDir
    Path dataDirectory;

    /** The line {@link InstalledPlugins} writes for the plugin that provides the queue on files. */
    private static final String ON_FILES = TaskQueue.class.getName() + " <- task-queue-file";

    @Test
    void the_queue_stays_in_memory_on_files_unless_it_is_asked_for() {
        assertThat(plugins()).doesNotContain(ON_FILES);
    }

    @Test
    void the_new_key_puts_the_queue_on_files() {
        assertThat(plugins("mindconnect.task-queue.persistence=file")).contains(ON_FILES);
    }

    @Test
    void the_key_of_an_earlier_release_still_puts_the_queue_on_files() {
        assertThat(plugins("mindconnect.task-queue.store=file")).contains(ON_FILES);
    }

    @Test
    void where_both_keys_are_set_the_new_one_wins() {
        assertThat(plugins("mindconnect.task-queue.store=file", "mindconnect.task-queue.persistence=memory"))
                .doesNotContain(ON_FILES);
    }

    @Test
    void closing_the_application_closes_the_queue_in_memory_and_on_files() {
        for (String persistence : List.of("memory", "file")) {
            List<TaskQueue> queue = new ArrayList<>();
            runner("mindconnect.task-queue.persistence=" + persistence)
                    .run(context -> queue.add(context.getBean(PluginRegistry.class).get(TaskQueue.class)));
            assertThatThrownBy(() -> queue.getFirst().submit(TaskSubmission.of("nobody-runs-this", Map.of())))
                    .as(persistence).hasMessageContaining("closed");
        }
    }

    @Test
    void a_queue_in_postgres_without_postgres_persistence_is_refused() {
        assertThat(startFailure("mindconnect.task-queue.persistence=postgres"))
                .hasRootCauseMessage("mindconnect.task-queue.persistence=postgres needs "
                        + "mindconnect.persistence.kind=postgres");
    }

    @Test
    void a_queue_in_postgres_without_the_postgres_starter_is_refused() {
        assertThat(startFailure("mindconnect.persistence=postgres", "mindconnect.task-queue.persistence=postgres"))
                .rootCause().hasMessageStartingWith("mindconnect.persistence.kind=postgres needs "
                        + "mc-agent-starter-postgres on the class path");
    }

    private Throwable startFailure(String... properties) {
        List<Throwable> failure = new ArrayList<>();
        runner(properties).run(context -> failure.add(context.getStartupFailure()));
        return failure.getFirst();
    }

    private String plugins(String... properties) {
        StringBuilder installed = new StringBuilder();
        runner(properties).run(context -> installed.append(InstalledPlugins.of(context.getBean(PluginRegistry.class))));
        return installed.toString();
    }

    private ApplicationContextRunner runner(String... properties) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=file",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
