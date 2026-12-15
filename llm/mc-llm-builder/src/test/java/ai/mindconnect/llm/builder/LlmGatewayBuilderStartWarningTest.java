package ai.mindconnect.llm.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The shortest program, a model config and nothing else, starts without a warning: the builder sets no
 * setting that no plugin it installs reads.
 */
class LlmGatewayBuilderStartWarningTest {

    @Test
    void configs_in_memory_set_no_setting_nobody_reads() {
        PrintStream before = System.err;
        ByteArrayOutputStream logged = new ByteArrayOutputStream();
        System.setErr(new PrintStream(logged, true, StandardCharsets.UTF_8));
        try (LlmGatewayBundle llm = new LlmGatewayBuilder()
                .config(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna"))
                .build()) {
            assertThat(llm.chatGateway()).isNotNull();
        } finally {
            System.setErr(before);
        }

        assertThat(logged.toString(StandardCharsets.UTF_8)).doesNotContain("Settings no installed plugin reads");
    }
}
