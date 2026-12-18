package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;

import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;

/**
 * The runtime starts once, after every bean is made and before the context's own refresh listeners hear of it:
 * the stored secrets are rewritten as it prepares, then the turns run. A failed start fails the context.
 */
class RuntimeStartTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_runtime_takes_up_its_work_once_the_context_is_up_in_one_order() {
        List<String> happened = new CopyOnWriteArrayList<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.migrations.enabled=false",
                        "mindconnect.encryption.secret-key=0123456789abcdef")
                .withBean("everyBeanMade", SmartInitializingSingleton.class, () -> () -> happened.add("every bean made"))
                .withBean("refreshed", ApplicationListener.class,
                        () -> (ApplicationListener<ContextRefreshedEvent>) event -> happened.add("context refreshed"))
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.after(RegistryHook.START, (start, none) -> {
                            happened.add("turns run");
                            return none;
                        });
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                        // Each store's configs are read where the secrets are rewritten.
                        registry.decorate(LlmConfigRepository.class, configs -> (LlmConfigRepository) Proxy.newProxyInstance(
                                getClass().getClassLoader(), new Class<?>[] {LlmConfigRepository.class}, (proxy, method, arguments) -> {
                                    if (method.getName().equals("findAll")) {
                                        happened.add("stored secrets rewritten");
                                    }
                                    try {
                                        return method.invoke(configs, arguments);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                }));
                    }
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(happened).containsSubsequence("every bean made", "stored secrets rewritten", "turns run",
                            "context refreshed");
                    assertThat(happened).containsOnlyOnce("turns run", "context refreshed");
                });
    }

    @Test
    void a_failed_start_fails_the_context_and_closes_the_runtime() {
        List<String> happened = new CopyOnWriteArrayList<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.migrations.enabled=false",
                        "mindconnect.encryption.secret-key=0123456789abcdef")
                .withBean("refreshed", ApplicationListener.class,
                        () -> (ApplicationListener<ContextRefreshedEvent>) event -> happened.add("context refreshed"))
                .withBean(Plugin.class, () -> Plugin.of("failing-start", registry -> {
                    registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                    registry.before(RegistryHook.START, start -> {
                        throw new IllegalStateException("the start fails");
                    });
                    registry.after(RegistryHook.CLOSE, (closing, none) -> {
                        happened.add("runtime closed");
                        return none;
                    });
                }))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context).getFailure().hasStackTraceContaining("the start fails");
                    assertThat(happened).containsExactly("runtime closed");
                });
    }
}
