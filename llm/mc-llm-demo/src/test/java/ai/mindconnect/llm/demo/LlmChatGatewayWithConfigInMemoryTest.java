package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.demo.adapter.openaisdk.OpenAiSdkChatModel;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigId;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The caller's view: an {@link LlmChatGateway} whose configs live in memory, with
 * a chat model of one's own behind it. The caller names a config, nothing else; model,
 * endpoint and key come from the stored config. A local server answers like OpenAI.
 */
class LlmChatGatewayWithConfigInMemoryTest {

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();

    private LlmConfigRepository configs;
    private LlmChatGateway chat;

    @BeforeEach
    void wire() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = ("data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\","
                    + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Rhine\"},\"finish_reason\":\"stop\"}],"
                    + "\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":1,\"total_tokens\":10}}\n\n"
                    + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();

        // The configs of one namespace, in memory.
        configs = new InMemoryLlmConfigRepository(LlmScopeSupplier.fixed("demo"));
        chat = new DefaultLlmChatGateway(configs,
                Map.of(StandardLlmModelProvider.OPENAI.providerId(), new OpenAiSdkChatModel()),
                // Placeholders such as ${DEMO_OPENAI_KEY:sk-test} resolve from the process environment.
                LlmConfigResolver::resolved);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void the_caller_names_only_the_config_and_the_stored_config_supplies_model_endpoint_and_key() {
        configs.save(new LlmConfig(LlmConfigId.random(), "agent-default", StandardLlmModelProvider.OPENAI, "gpt-test",
                "http://127.0.0.1:" + server.getAddress().getPort(), "${DEMO_OPENAI_KEY:sk-test}", 0.2, 256,
                Map.of(), null, false, null, null, null, null, null));
        List<LlmChatStreamChunk> chunks = new ArrayList<>();

        chat.chatStreaming(LlmChatGatewayRequest.of("agent-default", List.of(LlmMessage.user("A river in Germany?"))),
                chunks::add);

        assertThat(chunks).containsExactly(
                new LlmChatStreamChunk.TextDelta("Rhine"),
                new LlmChatStreamChunk.Done(FinishReason.STOP, 9, 1, 0, 0));
        assertThat(requestBody.get()).contains("\"model\":\"gpt-test\"", "A river in Germany?");
        assertThat(authorization.get()).isEqualTo("Bearer sk-test");
    }

    @Test
    void a_config_name_the_store_does_not_know_is_refused_before_any_call() {
        assertThatThrownBy(() -> chat.chatStreaming(
                LlmChatGatewayRequest.of("nobody-saved-this", List.of(LlmMessage.user("Hi"))), chunk -> { }))
                .isInstanceOf(UnknownLlmConfigException.class);
        assertThat(requestBody.get()).isNull();
    }
}
