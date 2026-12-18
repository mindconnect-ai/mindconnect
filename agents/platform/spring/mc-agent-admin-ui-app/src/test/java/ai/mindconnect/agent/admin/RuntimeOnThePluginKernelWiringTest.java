package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The real app, started: the runtime on the plugin kernel stands beside the
 * earlier one, built from the application's own beans, with the
 * application's stores behind its ports.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class RuntimeOnThePluginKernelWiringTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-runtime-wiring-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ApplicationContext context;

    @Test
    void its_services_are_asked_of_it_and_the_applications_stores_are_behind_its_ports() {
        PluginRegistry registry = context.getBean(PluginRegistry.class);
        assertThat(registry.find(SessionService.class)).isPresent();
        assertThat(registry.find(TurnService.class)).isPresent();
        assertThat(context.getBeansOfType(SessionService.class)).isEmpty();
        assertThat(context.getBeansOfType(TurnService.class)).isEmpty();
        // The application's agents and tools, next to what the capabilities contribute.
        assertThat(registry.all(SessionAgentResolver.class)).isNotEmpty();
        assertThat(registry.all(SessionToolResolver.class)).hasSizeGreaterThan(1);
        // Every provider call is kept as a trace: the runtime's own listener, not nobody.
        assertThat(registry.get(LlmCallTraceListener.class)).isNotSameAs(LlmCallTraceListener.NONE);
    }
}
