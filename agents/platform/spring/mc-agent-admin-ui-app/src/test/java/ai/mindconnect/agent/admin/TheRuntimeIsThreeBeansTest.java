package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.ClassUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.namespace.port.out.UserEmailResolver;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The real app, started: of the runtime, the context holds the runtime, its registry and its scope
 * supplier, and nothing else of what the runtime provides — every service is asked of the runtime. A bean
 * of a type the registry provides is one of the runtime's services lifted into the context, unless it is
 * listed here: the runtime's mapper, which the starter's controllers write with, beside Spring's, or a bean the
 * application hands the runtime.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class TheRuntimeIsThreeBeansTest {

    /** The domain side of the context. */
    private static final Set<Class<?>> RUNTIME = Set.of(LocalManagementRuntime.class, ThreadBoundScopeSupplier.class,
            PluginRegistry.class);

    /** Of a type the registry provides, but no service of the runtime lifted into the context. */
    private static final Set<Class<?>> NOT_THE_RUNTIMES = Set.of(
            // The runtime's mapper, by its name for the starter's controllers, and Spring Boot's, the application's.
            ObjectMapper.class, JsonMapperFactory.class,
            // The namespaces' address book, which the application hands the runtime and may replace.
            UserEmailResolver.class,
            // The application's encryption key, for its Spring beans; the runtime reads the same property itself.
            SecretCipher.class,
            // The MCP gateway and its administration, beans of the MCP starter that it hands the runtime.
            McpGateway.class, McpRegistryAdmin.class);

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-three-beans-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ConfigurableApplicationContext context;

    @Test
    void the_runtime_is_three_beans_and_no_service_of_it_is_one() {
        PluginRegistry registry = context.getBean(PluginRegistry.class);
        List<String> runtime = new ArrayList<>();
        List<String> services = new ArrayList<>();
        for (String name : context.getBeanDefinitionNames()) {
            if (!context.getBeanFactory().isSingleton(name)) {
                continue;
            }
            Class<?> type = context.getBean(name).getClass();
            if (RUNTIME.stream().anyMatch(own -> own.isAssignableFrom(type))) {
                runtime.add(name);
            } else if (NOT_THE_RUNTIMES.stream().noneMatch(listed -> listed.isAssignableFrom(type))
                    && providedBy(registry, type)) {
                services.add(name + " (" + type.getName() + ")");
            }
        }
        assertThat(runtime).containsExactlyInAnyOrder("managementRuntime", "scopeSupplier", "pluginRegistry");
        assertThat(services).as("services of the runtime that are beans").isEmpty();
        assertThat(NOT_THE_RUNTIMES).as("each listed one is a bean the registry provides, so the check sees it")
                .allSatisfy(listed -> assertThat(context.getBeansOfType(listed).values())
                        .anyMatch(bean -> providedBy(registry, bean.getClass())));
    }

    /** A server's scope: strict, no home namespace that an unbound thread would quietly work in. */
    @Test
    void the_scope_is_strict() {
        assertThat(context.getBean(ThreadBoundScopeSupplier.class).home()).isEmpty();
        assertThat(context.getBean(PluginRegistry.class).get(ai.mindconnect.agent.scope.ScopeSupplier.class))
                .isSameAs(context.getBean(ThreadBoundScopeSupplier.class));
    }

    /** Whether the registry provides the type, a superclass or an interface of it. */
    private static boolean providedBy(PluginRegistry registry, Class<?> type) {
        for (Class<?> superclass = type; superclass != null; superclass = superclass.getSuperclass()) {
            if (registry.provides(superclass)) {
                return true;
            }
        }
        return ClassUtils.getAllInterfacesForClassAsSet(type).stream().anyMatch(registry::provides);
    }
}
