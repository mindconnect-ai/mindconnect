package ai.mindconnect.agent.starter.virtualenv;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tools.virtualenv.OnBehalfTokens;
import ai.mindconnect.agent.tools.virtualenv.VirtualEnvWorkspaceProvider;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * What this module contributes is conditional, and a condition is only provable by starting a
 * context. The keys are the ones the servers' configurations already set.
 */
class VirtualEnvToolsAutoConfigurationTest {

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(VirtualEnvToolsAutoConfiguration.class))
                .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                // What a Boot application converts properties with: 5m as well as PT5M.
                .withInitializer(context -> context.getEnvironment()
                        .setConversionService(new ApplicationConversionService()));
    }

    @Test
    void without_a_server_or_with_an_empty_placeholder_nothing_is_wired() {
        runner().run(context -> assertThat(context).doesNotHaveBean(WorkspaceProvider.class));
        runner().withPropertyValues("mindconnect.virtual-env.client.url=")
                .run(context -> assertThat(context).doesNotHaveBean(WorkspaceProvider.class));
    }

    @Test
    void with_a_server_the_tools_work_there_and_durations_read_as_properties_are_written() {
        runner().withPropertyValues("mindconnect.virtual-env.client.url=http://localhost:9120",
                        "mindconnect.virtual-env.client.token=fixed",
                        "mindconnect.virtual-env.client.queue-timeout=5m",
                        "mindconnect.virtual-env.client.idle-timeout=PT1H")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(VirtualEnvWorkspaceProvider.class);
                    assertThat(context).doesNotHaveBean(OnBehalfTokens.class);
                });
    }

    @Test
    void the_environment_variables_of_a_running_installation_still_set_them() {
        // MINDCONNECT_VIRTUAL_ENV_CLIENT_* as Spring maps environment variables; the MC_VIRTUAL_ENV_* names of
        // application-server.yaml map onto the same properties there.
        runner().withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new org.springframework.core.env.SystemEnvironmentPropertySource("environment", java.util.Map.of(
                                "MINDCONNECT_VIRTUAL_ENV_CLIENT_URL", "http://localhost:9120",
                                "MINDCONNECT_VIRTUAL_ENV_CLIENT_ISSUER", "mindconnect-env",
                                "MINDCONNECT_VIRTUAL_ENV_CLIENT_TOKEN_LIFETIME", "2m"))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(VirtualEnvWorkspaceProvider.class);
                    assertThat(context.getBean(OnBehalfTokens.class).issuer()).isEqualTo("mindconnect-env");
                });
    }

    @Test
    void with_an_issuer_calls_are_signed_and_the_key_is_served_in_a_web_application() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(VirtualEnvToolsAutoConfiguration.class))
                .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                .withPropertyValues("mindconnect.virtual-env.client.url=http://localhost:9120",
                        "mindconnect.virtual-env.client.issuer=mindconnect-test")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(OnBehalfTokens.class).issuer()).isEqualTo("mindconnect-test");
                    assertThat(context).hasSingleBean(OnBehalfJwksController.class);
                    assertThat(context).hasSingleBean(WorkspaceProvider.class);
                });
    }
}
