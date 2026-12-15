package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.SmartLifecycle;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * In an application the data is migrated before the web server takes the first request and before the
 * first worker is put on the queue.
 */
class StartBeforeRequestsTest {

    /** Where Spring Boot starts the embedded web server: {@code WebServerStartStopLifecycle}. */
    private static final int WEB_SERVER_PHASE = Integer.MAX_VALUE - 2048;

    @TempDir
    Path dataDirectory;

    @Test
    void migrations_precede_the_first_request_and_the_first_worker() {
        List<String> happened = new CopyOnWriteArrayList<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.namespace=acme")
                .withBean("webServer", SmartLifecycle.class, () -> new WebServerStandIn(happened))
                .withBean(Plugin.class, () -> Plugin.of("recording", registry -> {
                    registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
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
                                    happened.add("worker");
                                }
                                try {
                                    return method.invoke(queue, args);
                                } catch (InvocationTargetException e) {
                                    throw e.getCause();
                                }
                            }));
                }))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(happened).first().isEqualTo("migration");
                    assertThat(happened).contains("web server opens", "worker");
                });
    }

    /** Stands where the embedded web server starts. */
    private static final class WebServerStandIn implements SmartLifecycle {

        private final List<String> happened;
        private volatile boolean running;

        WebServerStandIn(List<String> happened) {
            this.happened = happened;
        }

        @Override
        public void start() {
            happened.add("web server opens");
            running = true;
        }

        @Override
        public void stop() {
            running = false;
        }

        @Override
        public boolean isRunning() {
            return running;
        }

        @Override
        public int getPhase() {
            return WEB_SERVER_PHASE;
        }
    }
}
