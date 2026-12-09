package ai.mindconnect.llm.gateway.app;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import ai.mindconnect.common.env.EnvVarResolver;

/** A config any client writes here reads only the process variables the operator allows. */
class LlmGatewayVariablesTest {

    @Test
    void unset_the_seed_names_only_and_a_listed_name_or_a_star_when_set() {
        assertThat(System.getenv("PATH")).as("the test needs a variable the process has").isNotNull();

        EnvVarResolver seeds = LlmGatewayConfiguration.allowedVariables(new MockEnvironment());
        assertThat(seeds.get("PATH")).isEmpty();

        EnvVarResolver listed = LlmGatewayConfiguration.allowedVariables(
                new MockEnvironment().withProperty("mindconnect.environment.allowed-variables", "PATH"));
        assertThat(listed.get("PATH")).contains(System.getenv("PATH"));

        EnvVarResolver all = LlmGatewayConfiguration.allowedVariables(
                new MockEnvironment().withProperty("mindconnect.environment.allowed-variables", "*"));
        assertThat(all.get("PATH")).contains(System.getenv("PATH"));
    }
}
