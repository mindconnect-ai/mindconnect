package ai.mindconnect.llm.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** The LLM area on the plugin runtime by itself: configurations, gateways, the models closed with the registry. */
class LlmGatewayPluginTest {

    private final AtomicInteger closed = new AtomicInteger();
    private final LlmModelBundle models = new LlmModelBundle() {
        @Override
        public Map<LlmModelProviderId, LlmChatModel> chatModel() {
            return Map.of(StandardLlmModelProvider.OPENAI.providerId(), (endpoint, request, handler, cancellation, listener) -> {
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
        registry.install(new LlmRepositoryPlugin());
        registry.install(new LlmGatewayPlugin());
        registry.start();
        registry.get(LlmConfigRepository.class).save(LlmConfig.builder().name("fast")
                .provider(StandardLlmModelProvider.OPENAI).model("gpt-5.4-mini").apiKey("key").build());

        String answer = registry.get(LlmChatGateway.class)
                .chat(LlmChatGatewayRequest.of("fast", List.of(LlmMessage.user("Hi?")))).text();
        registry.close();

        assertThat(answer).isEqualTo("answered by gpt-5.4-mini");
        assertThat(closed).hasValue(1);
    }
}
