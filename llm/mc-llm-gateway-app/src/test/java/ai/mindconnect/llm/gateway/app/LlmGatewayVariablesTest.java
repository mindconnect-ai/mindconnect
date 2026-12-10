package ai.mindconnect.llm.gateway.app;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.plugin.PluginRegistry;

/** A config any client writes here reads only the process variables the operator allows. */
class LlmGatewayVariablesTest {

    @Test
    void unset_the_seed_names_only_and_a_listed_name_or_a_star_when_set() {
        assertThat(System.getenv("PATH")).as("the test needs a variable the process has").isNotNull();

        assertThat(variables(new MockEnvironment()).get("PATH")).isEmpty();
        assertThat(variables(new MockEnvironment().withProperty("mindconnect.environment.allowed-variables", "PATH"))
                .get("PATH")).contains(System.getenv("PATH"));
        assertThat(variables(new MockEnvironment().withProperty("mindconnect.environment.allowed-variables", "*"))
                .get("PATH")).contains(System.getenv("PATH"));
    }

    private static EnvVarResolver variables(MockEnvironment environment) {
        environment.setProperty("mindconnect.persistence.llm-configs.kind", "memory");
        try (PluginRegistry registry = new LlmGatewayConfiguration().llmRegistry(environment, new BoundTenantScope(),
                new DefaultListableBeanFactory().getBeanProvider(DataSource.class))) {
            return registry.get(EnvVarResolver.class);
        }
    }
}
