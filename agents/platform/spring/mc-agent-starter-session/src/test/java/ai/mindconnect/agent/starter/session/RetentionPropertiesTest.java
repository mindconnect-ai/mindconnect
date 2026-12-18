package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.management.retention.SessionRetentionPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * The retentions as properties: unset, a finished task is kept an hour and an idle session a day in
 * memory and for good on files; set, the queue forgets a finished task after the time given, and the
 * session retention is the one given.
 */
@Timeout(60)
class RetentionPropertiesTest {

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner(String persistence) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=" + persistence)
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry -> registry.provide(LlmChatGateway.class,
                        () -> (request, handler, cancellation, listener) -> { })));
    }

    @Test
    void unset_a_finished_task_is_kept_an_hour_and_an_idle_session_a_day_in_memory_and_for_good_on_files() {
        runner("memory").run(context -> {
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(registry.getSetting(InstallationSetting.TASK_QUEUE_RETENTION)).isEqualTo(Duration.ofHours(1));
            assertThat(SessionRetentionPlugin.retention(registry)).isEqualTo(Duration.ofHours(24));
        });
        runner("file").run(context -> assertThat(SessionRetentionPlugin.retention(context.getBean(PluginRegistry.class)))
                .isZero());
    }

    @Test
    void set_the_queue_forgets_a_finished_task_after_the_retention_and_the_session_retention_is_the_one_given() {
        runner("file").withPropertyValues("mindconnect.task-queue.retention=1ms",
                "mindconnect.task-queue.maintenance-interval=50ms", "mindconnect.sessions.retention=30d")
                .run(context -> {
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(SessionRetentionPlugin.retention(registry)).isEqualTo(Duration.ofDays(30));
                    TaskQueue queue = registry.get(TaskQueue.class);
                    queue.register("noop", task -> TaskOutcome.done("ok"));
                    String id = queue.submit(TaskSubmission.of("noop", Map.of()));
                    queue.await(id, Duration.ofSeconds(5));

                    long deadline = System.currentTimeMillis() + 10_000;
                    while (queue.get(id).isPresent() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(20);
                    }
                    assertThat(queue.get(id)).as("forgotten after the retention").isEmpty();
                });
    }
}
