package ai.mindconnect.agent.admin;

import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin UI on the real configuration with file persistence: every @UiEndpoint service is built and bound. */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false"
})
class EveryUiServiceIsBuiltTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-ui-services-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ApplicationContext context;

    @Test
    @SuppressWarnings("rawtypes")
    void every_endpoint_service_is_built_once() {
        List<String> missing = new ArrayList<>();
        int bound = 0;
        for (UiEndpointBinding binding : ServiceLoader.load(UiEndpointBinding.class)) {
            bound++;
            try {
                if (context.getBeanNamesForType(binding.type()).length != 1) {
                    missing.add(binding.type().getName() + ": " + context.getBeanNamesForType(binding.type()).length
                            + " beans");
                } else {
                    context.getBean(binding.type());
                }
            } catch (RuntimeException e) {
                missing.add(binding.type().getName() + ": " + e.getMessage());
            }
        }
        assertThat(bound).isGreaterThanOrEqualTo(34);
        assertThat(missing).as("UI services that could not be built").isEmpty();
    }
}
