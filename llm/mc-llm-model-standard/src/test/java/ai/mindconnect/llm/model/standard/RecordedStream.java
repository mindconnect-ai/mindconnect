package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A provider's streamed answer played back by a local server on every path, and what a chat
 * model made of it: the chunk the stream ended with and the call event the listener heard.
 */
public record RecordedStream(LlmChatStreamChunk.Done done, LlmCallEvent event) {

    /** Streams {@code sseBody} to one call of {@code chatModel} for {@code model}. */
    public static RecordedStream play(LlmChatModel chatModel, String model, String sseBody) {
        return play(chatModel, model, sseBody, Cancellation.none());
    }

    /** As {@link #play(LlmChatModel, String, String)}, with the caller's {@code cancellation}. */
    public static RecordedStream play(LlmChatModel chatModel, String model, String sseBody, Cancellation cancellation) {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] payload = sseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, payload.length);
            exchange.getResponseBody().write(payload);
            exchange.close();
        });
        server.start();
        try {
            List<LlmChatStreamChunk> chunks = new ArrayList<>();
            List<LlmCallEvent> events = new ArrayList<>();
            LlmModelEndpoint endpoint = new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort(), "sk-test");
            chatModel.chatStreaming(endpoint,
                    TestModelSettings.of(endpoint.baseUrl(), model, 0.7, 1024, Map.of())
                            .request(List.of(LlmMessage.user("hi"))),
                    chunks::add, cancellation, events::add);
            return new RecordedStream((LlmChatStreamChunk.Done) chunks.get(chunks.size() - 1), events.get(0));
        } finally {
            server.stop(0);
        }
    }
}
