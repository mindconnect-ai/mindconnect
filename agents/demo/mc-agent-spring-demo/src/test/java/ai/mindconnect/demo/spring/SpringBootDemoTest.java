package ai.mindconnect.demo.spring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application of {@link SpringBootDemo} starts with its {@code application.yaml}, its model config
 * comes from there, its clock bean is a tool the agent is offered, and its runner gets its answer
 * through the starter's beans on that config; a chat the test speaks for stands in for OpenAI.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class SpringBootDemoTest {

    /** The config each call was routed by. */
    static final List<String> ROUTED = new CopyOnWriteArrayList<>();
    /** The tools each call offered the model. */
    static final List<String> OFFERED = new CopyOnWriteArrayList<>();

    @Autowired
    PluginRegistry registry;

    @TestConfiguration
    static class FixedChat {

        /** The application's own plugin comes after the starter's: its chat is the one that answers. */
        @Bean
        Plugin fixedChat() {
            LlmChatGateway chat = (request, handler, cancellation, listener) -> {
                ROUTED.add(request.configName());
                request.tools().forEach(tool -> OFFERED.add(tool.name()));
                handler.accept(new LlmChatStreamChunk.TextDelta("It is 9:41 in Canberra."));
            };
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
    void the_runner_asks_through_the_starters_management_runtime_and_prints_the_answer(CapturedOutput output) {
        assertThat(output.getOut()).contains("> What time is it in Canberra?", "It is 9:41 in Canberra.");
        assertThat(ROUTED).as("the agent names the one config there is").contains("openai");
        assertThat(OFFERED).as("the @ToolMethod bean is a tool of the agent").contains("current_time");
    }

    @Test
    void the_model_config_comes_from_application_yaml_with_its_key_a_reference() {
        LlmConfig openai = registry.get(LlmConfigRepository.class).findByName("openai").orElseThrow();

        assertThat(openai.model()).isEqualTo("gpt-6-luna");
        assertThat(openai.apiKey()).isEqualTo("${OPENAI_API_KEY}");
    }
}
