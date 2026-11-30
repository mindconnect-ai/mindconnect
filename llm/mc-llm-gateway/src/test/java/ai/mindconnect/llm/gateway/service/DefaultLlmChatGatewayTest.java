package ai.mindconnect.llm.gateway.service;


import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.*;
import ai.mindconnect.llm.management.api.domain.*;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;


import static org.assertj.core.api.Assertions.*;

class DefaultLlmChatGatewayTest {

    private DefaultLlmChatGateway service;
    private LlmConfigRepository repo;
    private LlmConfig config;

    @BeforeEach
    void setUp() {
        Map<LlmConfigId, LlmConfig> store = new ConcurrentHashMap<>();
        repo = new LlmConfigRepository() {
            @Override public void save(LlmConfig c) { store.put(c.id(), c); }
            @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.ofNullable(store.get(id)); }
            @Override public Optional<LlmConfig> findByName(String name) { return store.values().stream().filter(c -> c.name().equals(name)).findFirst(); }
            @Override public List<LlmConfig> findAll() { return store.values().stream().toList(); }
            @Override public void deleteById(LlmConfigId id) { store.remove(id); }
        };
        config = LlmConfig.builder()
                .name("test")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("llama3")
                .baseUrl("http://localhost:1234")
                .build();
        repo.save(config);

        LlmChatModel stubChatModel = new LlmChatModel() {
            @Override
            public void chatStreaming(LlmModelEndpoint endpoint, LlmChatModelRequest req,
                                      Consumer<LlmChatStreamChunk> handler,
                                      Cancellation cancellation,
                                      ai.mindconnect.llm.model.api.port.out.LlmCallListener listener) {
                handler.accept(new LlmChatStreamChunk.TextDelta("Hello "));
                handler.accept(new LlmChatStreamChunk.TextDelta("from "));
                handler.accept(new LlmChatStreamChunk.TextDelta("LM Studio"));
                handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 10, 5, 0, 0));
            }
        };

        service = new DefaultLlmChatGateway(repo, Map.of(new LlmModelProviderId("LM_STUDIO"), stubChatModel),
                config -> config);
    }

    @Test
    void chatStreamingDeliversChunks() {
        LlmChatGatewayRequest request = LlmChatGatewayRequest.of(config.name(),
                List.of(LlmMessage.user("Hi")));

        List<String> textParts = new ArrayList<>();
        FinishReason[] finishCaught = new FinishReason[1];
        service.chatStreaming(request, chunk -> {
            switch (chunk) {
                case LlmChatStreamChunk.TextDelta td -> textParts.add(td.text());
                case LlmChatStreamChunk.Done d -> finishCaught[0] = d.finishReason();
                case LlmChatStreamChunk.ToolCallDelta ignored -> {}
                case LlmChatStreamChunk.ThinkingDelta ignored -> {}
            }
        });

        assertThat(String.join("", textParts)).isEqualTo("Hello from LM Studio");
        assertThat(finishCaught[0]).isEqualTo(FinishReason.STOP);
    }

    @Test
    void throwsWhenConfigNotFound() {
        LlmChatGatewayRequest request = LlmChatGatewayRequest.of("unknown-config",
                List.of(LlmMessage.user("Hi")));
        assertThatThrownBy(() -> service.chatStreaming(request, c -> {}))
                .isInstanceOf(ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException.class)
                .hasMessageContaining("LlmConfig not found");
    }
}
