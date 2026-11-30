package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

class SingleConfigLlmChatGatewayTest {

    @Test
    void sendsEveryRequestWithItsConfigToTheChatModel() {
        LlmConfig config = LlmConfig.builder()
                .name("mini")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey("sk-test")
                .build();
        AtomicReference<LlmModelEndpoint> sentEndpoint = new AtomicReference<>();
        AtomicReference<LlmChatModelRequest> sentRequest = new AtomicReference<>();
        LlmChatModel chatModel = (endpoint, request, handler, cancellation, listener) -> {
            sentEndpoint.set(endpoint);
            sentRequest.set(request);
            listener.onCall(new LlmCallEvent(Instant.now(), 0, null, request.model(), 1, 1, 0, 0, "STOP", "{}",
                    List.of(), null, null, null));
            handler.accept(new LlmChatStreamChunk.TextDelta("hi"));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };
        LlmChatGatewayRequest request = LlmChatGatewayRequest.of("any-name", List.of(LlmMessage.user("Hello")));
        List<LlmChatStreamChunk> chunks = new ArrayList<>();
        List<LlmCallEvent> events = new ArrayList<>();

        new SingleConfigLlmChatGateway(chatModel, config).chatStreaming(request, chunks::add,
                Cancellation.none(), events::add);

        assertThat(sentEndpoint.get().apiKey()).isEqualTo("sk-test");
        assertThat(sentEndpoint.get().baseUrl()).isEqualTo("https://api.openai.com");
        assertThat(sentRequest.get().model()).isEqualTo("gpt-5.4-mini");
        assertThat(sentRequest.get().messages()).isEqualTo(request.messages());
        assertThat(sentRequest.get().temperature()).isEqualTo(config.defaultTemperature());
        assertThat(events).extracting(LlmCallEvent::llmConfigName).containsExactly("mini");
        assertThat(chunks).hasSize(2);
    }
}
