package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * The order of the work at start: the data is migrated before any worker is put on the queue, so no turn
 * an earlier process left, no sweep and no transcription runs on data of an earlier version.
 */
class StartOrderTest {

    @TempDir
    Path data;

    @Test
    void every_migration_runs_before_the_first_worker_is_put_on_the_queue() {
        List<String> happened = new CopyOnWriteArrayList<>();
        Plugin recording = Plugin.of("recording", registry -> {
            registry.contribute(Migration.class, new Migration() {
                @Override
                public String id() {
                    return "record";
                }

                @Override
                public String version() {
                    return "99.0.0";
                }

                @Override
                public String migrate() {
                    happened.add("migration");
                    return "recorded";
                }
            });
            registry.decorate(TaskQueue.class, queue -> (TaskQueue) Proxy.newProxyInstance(
                    TaskQueue.class.getClassLoader(), new Class<?>[] {TaskQueue.class}, (proxy, method, args) -> {
                        if (method.getName().equals("register")) {
                            happened.add("worker " + args[0]);
                        }
                        try {
                            return method.invoke(queue, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }));
        });

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data)
                .setting("sessions", PersistenceSetting.of(Persistence.MEMORY))
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(recording)
                .build()) {
            assertThat(happened).first().isEqualTo("migration");
            assertThat(happened).anyMatch(step -> step.startsWith("worker "));
        }
    }
}
