package ai.mindconnect.llm.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** The LLM area on the plugin runtime by itself: configurations, gateways, the models closed with the registry. */
class LlmGatewayPluginTest {

    private final AtomicInteger closed = new AtomicInteger();
    private final LlmModelBundle models = new LlmModelBundle() {
        @Override
        public Map<LlmModelProviderId, LlmChatModel> chatModels() {
            return Map.of(new LlmModelProviderId(StandardLlmModelProvider.OPENAI.id()), (endpoint, request, handler, cancellation, listener) -> {
                handler.accept(new LlmChatStreamChunk.TextDelta("answered by " + request.model()));
                handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
            });
        }

        @Override
        public void close() {
            closed.incrementAndGet();
        }
    };

    @Test
    void a_registry_with_the_two_llm_plugins_chats_on_a_stored_configuration() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmModelBundle.class, () -> models);
        registry.add(new LlmConfigPlugin());
        registry.add(new LlmGatewayPlugin());
        registry.start();
        registry.get(LlmConfigRepository.class).save(LlmConfig.of("fast", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini").withApiKey("key"));

        String answer = registry.get(LlmChatGateway.class)
                .chat(LlmChatGatewayRequest.of("fast", List.of(LlmMessage.user("Hi?")))).text();
        registry.close();

        assertThat(answer).isEqualTo("answered by gpt-5.4-mini");
        assertThat(closed).hasValue(1);
    }

    @Test
    void a_placeholder_written_in_the_ui_reads_no_process_variable_the_operator_did_not_allow() {
        EnvVarResolver variables = LlmConfigPlugin.processVariables(LlmConfigPlugin.ALLOWED_VARIABLES.defaultValue());

        assertThat(System.getenv("PATH")).as("the test needs a variable the process has").isNotNull();
        assertThat(variables.get("PATH")).isEmpty();
        assertThat(variables.asMap()).doesNotContainKey("PATH");
        assertThatThrownBy(() -> variables.resolve("${PATH}")).isInstanceOf(IllegalStateException.class);
        assertThat(variables.resolve("${PATH:none}")).isEqualTo("none");
    }

    @Test
    void an_allowed_variable_resolves_and_a_star_allows_every_one() {
        assertThat(LlmConfigPlugin.processVariables(List.of("PATH")).resolve("${PATH}")).isEqualTo(System.getenv("PATH"));
        assertThat(LlmConfigPlugin.processVariables(List.of("*")).get("PATH")).contains(System.getenv("PATH"));
    }
}
