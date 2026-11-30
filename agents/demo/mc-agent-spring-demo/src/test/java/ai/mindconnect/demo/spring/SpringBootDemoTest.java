package ai.mindconnect.demo.spring;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application of {@link SpringBootDemo} starts with its {@code application.yaml}, and its runner gets
 * its answer through the starter's beans; a chat the test speaks for stands in for OpenAI.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class SpringBootDemoTest {

    @TestConfiguration
    static class FixedChat {

        /** The application's own plugin comes after the starter's: its chat is the one that answers. */
        @Bean
        Plugin fixedChat() {
            LlmChatGateway chat = (request, handler, cancellation, listener) ->
                    handler.accept(new LlmChatStreamChunk.TextDelta("Canberra."));
            return new Plugin() {
                @Override
                public String name() {
                    return "fixed-chat";
                }

                @Override
                public void install(PluginRegistry registry) {
                    registry.provide(LlmChatGateway.class, () -> chat);
                }
            };
        }
    }

    @Test
    void the_runner_asks_through_the_starters_session_runtime_and_prints_the_answer(CapturedOutput output) {
        assertThat(output.getOut()).contains("> What is the capital of Australia?", "Canberra.");
    }
}
