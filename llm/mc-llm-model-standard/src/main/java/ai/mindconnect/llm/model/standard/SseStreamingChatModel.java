package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.model.port.out.LlmCallListener;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.function.Consumer;

/**
 * The call every streaming provider makes the same way: send one JSON
 * request, read the answer as server-sent events, book what
 * each block contributed, tell the listener how it went, and end with one
 * {@link LlmChatStreamChunk.Done}. A provider adds its request body, its HTTP
 * request and how one block is parsed; nothing else differs on the wire.
 *
 * <p>A transient provider error (rate limit, overload) leaves as an
 * {@link ai.mindconnect.llm.model.domain.LlmTransientException} before anything
 * streamed, which is what lets the retry decorator try again safely.
 */
public abstract class SseStreamingChatModel implements LlmChatModel {

    private static final Logger log = LoggerFactory.getLogger(SseStreamingChatModel.class);

    protected static final MediaType JSON = MediaType.get("application/json");

    protected final OkHttpClient httpClient;
    protected final ObjectMapper objectMapper;
    protected final ObjectWriter prettyWriter;
    private final String provider;

    /** @param provider the provider's name in logs and error messages */
    protected SseStreamingChatModel(String provider, OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.provider = provider;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.prettyWriter = objectMapper.writerWithDefaultPrettyPrinter();
    }

    /**
     * What one call accumulates while its stream arrives: the provider's
     * tool-call builders and parse state. One per call, since a chat model
     * serves many calls at once.
     */
    /**
     * The name, description and parameter schema every provider sends for a tool, put on
     * {@code node}; the schema goes under {@code schemaField}, the rest of the shape is the provider's.
     */
    public static ObjectNode describeTool(ObjectNode node, ToolDefinition tool, String schemaField, ObjectMapper mapper) {
        node.put("name", tool.name());
        node.put("description", tool.description());
        node.set(schemaField, mapper.valueToTree(tool.parametersSchema()));
        return node;
    }

    protected abstract static class Stream {

        /** What one SSE block contributed; the chunks go to the handler on the way. */
        protected abstract StreamDelta parse(String block, Consumer<LlmChatStreamChunk> handler);

        /** What was held back until the stream ended; nothing, for most providers. */
        protected StreamDelta flush(Consumer<LlmChatStreamChunk> handler) {
            return StreamDelta.NONE;
        }

        /** The complete tool calls, for the trace. */
        protected abstract List<ToolCall> toolCalls();
    }

    protected abstract Stream newStream();

    protected abstract ObjectNode buildRequestNode(LlmChatModelRequest request) throws IOException;

    protected abstract Request httpRequest(LlmModelEndpoint endpoint, LlmChatModelRequest request, String body);

    /**
     * Executes the call. A provider that answers a refused field with a
     * second attempt replaces {@code call[0]}, so the cancellation hook
     * reaches the attempt in flight.
     */
    protected Response open(Call[] call, LlmModelEndpoint endpoint, LlmChatModelRequest request,
                            ObjectNode requestNode) throws IOException {
        return call[0].execute();
    }

    @Override
    public final void chatStreaming(LlmModelEndpoint endpoint, LlmChatModelRequest request,
                                    Consumer<LlmChatStreamChunk> handler,
                                    Cancellation cancellation,
                                    LlmCallListener listener) {
        log.debug("{} stream → model={} messages={} tools={}", provider, request.model(),
                request.messages() == null ? 0 : request.messages().size(),
                request.tools() == null ? 0 : request.tools().size());
        LlmCallEventBuilder trace = new LlmCallEventBuilder(request.model());
        Stream stream = newStream();
        StringBuilder assistantText = new StringBuilder();
        Integer errorStatus = null;
        String errorBody = null;

        ObjectNode requestNode;
        String body;
        try {
            requestNode = buildRequestNode(request);
            trace.request(prettyWriter, requestNode);
            LlmWireLog.request(prettyWriter, requestNode);
            body = objectMapper.writeValueAsString(requestNode);
        } catch (IOException e) {
            trace.reportFailure(listener, null, e.getMessage());
            throw new RuntimeException("Failed to build " + provider + " request", e);
        }

        Call[] call = { httpClient.newCall(httpRequest(endpoint, request, body)) };
        Cancellation.Registration abort = cancellation.registerAbort(() -> call[0].cancel());

        int textTokenCount = 0;
        int inputTokens = 0;
        int outputTokens = 0;
        int cachedInputTokens = 0;
        int reasoningTokens = 0;
        FinishReason finish = FinishReason.STOP;
        StringBuilder debugAccumulatedText = LlmWireLog.enabled() ? new StringBuilder() : null;
        boolean cancelledClean = false;

        try (Response response = open(call, endpoint, request, requestNode)) {
            if (!response.isSuccessful()) {
                errorStatus = response.code();
                errorBody = response.body() != null ? response.body().string() : "(no body)";
                throw LlmHttpError.failure(log, provider, request.model(), errorStatus,
                        response.header("retry-after"), errorBody);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body().byteStream()))) {
                SseBlockReader sseBlockReader = new SseBlockReader(reader, cancellation);
                String block;
                StreamDelta d = StreamDelta.NONE;
                while (!d.endOfStream() && (block = sseBlockReader.next()) != null) {
                    trace.responseEvents().add(block);
                    d = stream.parse(block, handler);
                    textTokenCount += d.textDeltas();
                    if (d.text() != null) {
                        assistantText.append(d.text());
                        if (debugAccumulatedText != null) debugAccumulatedText.append(d.text());
                    }
                    if (d.finishReason() != null) finish = d.finishReason();
                    if (d.inputTokens() > 0) inputTokens = d.inputTokens();
                    if (d.outputTokens() > 0) outputTokens = d.outputTokens();
                    if (d.cachedInputTokens() > 0) cachedInputTokens = d.cachedInputTokens();
                    if (d.reasoningTokens() > 0) reasoningTokens = d.reasoningTokens();
                }
                cancelledClean = sseBlockReader.cancelled();
                if (sseBlockReader.trailing() != null) trace.responseEvents().add(sseBlockReader.trailing());
                // After a cancel nothing more may reach the handler.
                if (!cancelledClean) {
                    StreamDelta tail = stream.flush(handler);
                    textTokenCount += tail.textDeltas();
                    if (tail.text() != null) {
                        assistantText.append(tail.text());
                        if (debugAccumulatedText != null) debugAccumulatedText.append(tail.text());
                    }
                }
            }
        } catch (IOException e) {
            if (call[0].isCanceled() || cancellation.isCancelled()) {
                cancelledClean = true;
            } else {
                trace.response(LlmCallEventBuilder.summary(assistantText, stream.toolCalls()),
                        new LlmChatStreamChunk.Done(finish, inputTokens, outputTokens, cachedInputTokens, reasoningTokens));
                trace.reportFailure(listener, errorStatus, errorBody != null ? errorBody : e.getMessage());
                throw new RuntimeException("Failed to stream from " + provider, e);
            }
        } catch (RuntimeException e) {
            trace.response(LlmCallEventBuilder.summary(assistantText, stream.toolCalls()),
                    new LlmChatStreamChunk.Done(finish, inputTokens, outputTokens, cachedInputTokens, reasoningTokens));
            trace.reportFailure(listener, errorStatus, errorBody);
            throw e;
        } finally {
            abort.unregister();
        }

        LlmChatStreamChunk.Done done = new LlmChatStreamChunk.Done(finish, inputTokens, outputTokens,
                cachedInputTokens, reasoningTokens);
        trace.response(LlmCallEventBuilder.summary(assistantText, stream.toolCalls()), done);
        trace.report(listener);
        if (cancelledClean) {
            log.debug("{} stream cancelled by caller after {}ms", provider, trace.elapsedMillis());
            return;
        }
        if (debugAccumulatedText != null && debugAccumulatedText.length() > 0) {
            LlmWireLog.response(textTokenCount, debugAccumulatedText);
        }
        log.debug("{} stream ← finish={} text-tokens={} in={}t (cached {}t) out={}t (reasoning {}t) {}ms",
                provider, finish, textTokenCount, inputTokens, cachedInputTokens, outputTokens, reasoningTokens,
                trace.elapsedMillis());
        handler.accept(done);
    }
}
