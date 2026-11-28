package ai.mindconnect.agent.loop.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.runtime.api.domain.FinishReason;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.domain.LlmStreamChunk;

class LlmGatewayChatTest {

    @Test
    void sendsEveryRequestWithItsConfigToTheGateway() {
        LlmConfig config = LlmConfig.openAi("mini", "gpt-5.4-mini", "sk-test");
        AtomicReference<LlmConfig> sentConfig = new AtomicReference<>();
        AtomicReference<LlmRequest> sentRequest = new AtomicReference<>();
        LlmGateway gateway = (cfg, request, handler, cancellation, listener) -> {
            sentConfig.set(cfg);
            sentRequest.set(request);
            handler.accept(new LlmStreamChunk.TextDelta("hi"));
            handler.accept(new LlmStreamChunk.Done(FinishReason.STOP, 1, 1));
        };
        LlmRequest request = LlmRequest.streaming("any-name", List.of(LlmMessage.user("Hello")));
        List<LlmStreamChunk> chunks = new ArrayList<>();

        new LlmGatewayChatService(gateway, config).chatStreaming(request, chunks::add);

        assertThat(sentConfig.get()).isSameAs(config);
        assertThat(sentRequest.get()).isSameAs(request);
        assertThat(chunks).hasSize(2);
    }
}
