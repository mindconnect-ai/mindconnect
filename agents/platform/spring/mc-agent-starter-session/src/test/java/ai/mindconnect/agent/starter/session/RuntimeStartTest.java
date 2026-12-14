package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;

import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The runtime takes up its work once, after every bean is made and before the context's own refresh listeners
 * hear of it: first the tools bind, then the turns run, then the stored secrets are rewritten.
 */
class RuntimeStartTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_runtime_takes_up_its_work_once_the_context_is_up_in_one_order() {
        List<String> happened = new CopyOnWriteArrayList<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.migrations.enabled=false")
                .withBean(SecretCipher.class, () -> new SecretCipher("0123456789abcdef"))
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

                    @Override
                    public void startWork() {
                        happened.add("turns run");
                    }
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(happened).containsSubsequence("every bean made", "turns run", "stored secrets rewritten",
                            "context refreshed");
                    assertThat(happened).containsOnlyOnce("turns run", "context refreshed");
                });
    }

    @Test
    @SuppressWarnings("unchecked")
    void the_tools_bind_before_the_turns_run_and_the_secrets_are_rewritten_last() {
        PluginRegistry registry = mock(PluginRegistry.class);
        ToolRegistryPlugin tools = mock(ToolRegistryPlugin.class);
        when(registry.get(ToolRegistryPlugin.class)).thenReturn(tools);
        LlmConfigRepository configs = mock(LlmConfigRepository.class);
        when(registry.get(LlmConfigRepository.class)).thenReturn(configs);
        when(registry.get(VectorStoreService.class)).thenReturn(mock(VectorStoreService.class));
        ObjectProvider<SecretCipher> encryption = mock(ObjectProvider.class);
        SecretCipher key = new SecretCipher("0123456789abcdef");
        doAnswer(invocation -> {
            ((Consumer<SecretCipher>) invocation.getArgument(0)).accept(key);
            return null;
        }).when(encryption).ifAvailable(any());

        new RuntimeStart(registry, ScopeSupplier.withHome(new Namespace("acme")), new Namespace("acme"), encryption,
                mock(ObjectProvider.class)).start();

        InOrder order = inOrder(tools, registry, configs);
        order.verify(tools).warmUp();
        order.verify(registry).startWork();
        order.verify(configs).findAll();
    }
}
