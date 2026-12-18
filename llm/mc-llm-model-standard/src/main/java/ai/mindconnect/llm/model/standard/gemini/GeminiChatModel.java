package ai.mindconnect.llm.model.standard.gemini;

import ai.mindconnect.llm.model.standard.SseBlockReader;
import ai.mindconnect.llm.model.standard.SseStreamingChatModel;
import ai.mindconnect.llm.model.standard.StreamDelta;
import ai.mindconnect.llm.model.domain.*;
import ai.mindconnect.llm.model.domain.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Google Gemini adapter using the v1beta streamGenerateContent SSE endpoint.
 * <p>
 * Wire differences from the OpenAI format:
 * <ul>
 *   <li>Auth via {@code ?key=} query parameter — no Authorization header.</li>
 *   <li>Endpoint: {@code /v1beta/models/{model}:streamGenerateContent?alt=sse&key={apiKey}}</li>
 *   <li>System prompt is a top-level {@code systemInstruction} with a {@code parts} array.</li>
 *   <li>Assistant role is {@code model}, not {@code assistant}.</li>
 *   <li>Tool results are {@code functionResponse} parts in a {@code user} turn.</li>
 *   <li>Tool calls arrive as {@code functionCall} parts, not {@code tool_calls} deltas.</li>
 *   <li>Finish reason and token usage arrive in {@code candidates[0].finishReason}
 *       and {@code usageMetadata} on each chunk (last non-empty value wins).
 *       {@code promptTokenCount} includes the cached content
 *       ({@code cachedContentTokenCount}); {@code candidatesTokenCount} leaves out the
 *       thinking ({@code thoughtsTokenCount}), which is billed as output and counted here
 *       as such.</li>
 * </ul>
 */
public class GeminiChatModel extends SseStreamingChatModel {

    private static final Logger log = LoggerFactory.getLogger(GeminiChatModel.class);


    public GeminiChatModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        super("Gemini", httpClient, objectMapper);
    }

    @Override
    protected Request httpRequest(LlmModelEndpoint endpoint, LlmChatModelRequest request, String body) {
        String url = endpoint.baseUrl() + "/v1beta/models/" + request.model()
                + ":streamGenerateContent?alt=sse&key=" + endpoint.apiKey();
        return new Request.Builder().url(url).post(RequestBody.create(body, JSON)).build();
    }

    @Override
    protected Stream newStream() {
        return new GeminiStream();
    }

    /** One generateContent stream. Gemini sends a tool call whole, so the calls are collected, not built. */
    private final class GeminiStream extends Stream {
        private final List<ToolCall> captured = new ArrayList<>();

        @Override
        protected StreamDelta parse(String block, Consumer<LlmChatStreamChunk> handler) {
            String dataLine = SseBlockReader.dataLine(block);
            if (dataLine == null) return StreamDelta.NONE;
            return parseGeminiData(dataLine, captured, handler);
        }

        @Override
        protected List<ToolCall> toolCalls() {
            return new ArrayList<>(captured);
        }
    }

    private StreamDelta parseGeminiData(String data, List<ToolCall> capturedToolCalls,
                                          Consumer<LlmChatStreamChunk> handler) {
        try {
            JsonNode root = objectMapper.readTree(data);
            JsonNode candidate = root.path("candidates").path(0);
            JsonNode content = candidate.path("content");
            JsonNode parts = content.path("parts");

            StringBuilder textAcc = new StringBuilder();
            int textDeltas = 0;
            if (parts.isArray()) {
                for (JsonNode part : parts) {
                    if (part.has("text")) {
                        String text = part.path("text").asText("");
                        if (!text.isEmpty()) {
                            handler.accept(new LlmChatStreamChunk.TextDelta(text));
                            textAcc.append(text);
                            textDeltas++;
                        }
                    } else if (part.has("functionCall")) {
                        JsonNode fc = part.path("functionCall");
                        int index = capturedToolCalls.size();
                        String name = fc.path("name").asText(null);
                        // Generate a stable id since Gemini doesn't supply one;
                        // downstream tooling needs a tool_call_id for pairing.
                        String id = "gemini-call-" + index;
                        Map<String, Object> args;
                        try {
                            args = objectMapper.convertValue(fc.path("args"), new TypeReference<>() {});
                            if (args == null) args = new HashMap<>();
                        } catch (Exception e) {
                            args = new HashMap<>();
                        }
                        // Gemini 2.5+ attaches a thoughtSignature to the part; it
                        // MUST be echoed back when this call is replayed in history,
                        // or the next request fails with HTTP 400.
                        String thoughtSignature = part.path("thoughtSignature").asText(null);
                        String argsJson = objectMapper.writeValueAsString(fc.path("args"));
                        handler.accept(new LlmChatStreamChunk.ToolCallDelta(index, id, name, null, thoughtSignature));
                        handler.accept(new LlmChatStreamChunk.ToolCallDelta(index, null, null, argsJson, null));
                        capturedToolCalls.add(new ToolCall(id, name, args, thoughtSignature));
                    }
                }
            }

            FinishReason finish = null;
            String finishRaw = candidate.path("finishReason").asText(null);
            if (finishRaw != null && !finishRaw.isEmpty() && !"null".equals(finishRaw)) {
                finish = parseFinishReason(finishRaw);
            }

            JsonNode usage = root.path("usageMetadata");
            int thoughts = usage.path("thoughtsTokenCount").asInt(0);
            return new StreamDelta(textAcc.length() > 0 ? textAcc.toString() : null,
                    textDeltas, finish, usage.path("promptTokenCount").asInt(0),
                    usage.path("candidatesTokenCount").asInt(0) + thoughts,
                    usage.path("cachedContentTokenCount").asInt(0), thoughts, false);
        } catch (Exception e) {
            log.warn("Failed to parse Gemini event: {} — payload: {}", e.getMessage(), data);
            return StreamDelta.NONE;
        }
    }

    private static FinishReason parseFinishReason(String raw) {
        return switch (raw) {
            case "STOP" -> FinishReason.STOP;
            case "MAX_TOKENS" -> FinishReason.LENGTH;
            // Gemini signals tool use via parts, not a distinct finish reason,
            // but guard against future API changes.
            case "TOOL_CALL" -> FinishReason.TOOL_CALLS;
            default -> FinishReason.ERROR;
        };
    }

    @Override
    protected ObjectNode buildRequestNode(LlmChatModelRequest request) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();

        ObjectNode genConfig = root.putObject("generationConfig");
        genConfig.put("temperature", request.temperature());
        genConfig.put("maxOutputTokens", request.maxOutputTokens());

        List<LlmMessage> nonSystemMessages = new ArrayList<>();
        for (LlmMessage msg : request.messages()) {
            if (msg.role() == MessageRole.SYSTEM) {
                ObjectNode sysInstruction = root.putObject("systemInstruction");
                ArrayNode parts = sysInstruction.putArray("parts");
                parts.addObject().put("text", msg.contentOrEmpty());
            } else {
                nonSystemMessages.add(msg);
            }
        }

        ArrayNode contents = root.putArray("contents");
        // functionResponse.name must be the declared function name; our ids are
        // per turn ("gemini-call-0" again in the next one), so the latest call wins.
        Map<String, String> toolNameById = new HashMap<>();
        for (LlmMessage msg : nonSystemMessages) {
            ObjectNode turn = contents.addObject();

            if (msg.role() == MessageRole.TOOL) {
                turn.put("role", "user");
                ArrayNode parts = turn.putArray("parts");
                ObjectNode part = parts.addObject();
                ObjectNode funcResp = part.putObject("functionResponse");
                funcResp.put("name", toolNameById.getOrDefault(msg.toolCallId(), msg.toolCallId()));
                funcResp.putObject("response").put("content", msg.contentOrEmpty());
            } else if (msg.role() == MessageRole.ASSISTANT
                    && msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                turn.put("role", "model");
                ArrayNode parts = turn.putArray("parts");
                if (msg.content() != null && !msg.content().isBlank()) {
                    parts.addObject().put("text", msg.content());
                }
                for (ToolCall tc : msg.toolCalls()) {
                    toolNameById.put(tc.id(), tc.name());
                    ObjectNode part = parts.addObject();
                    // Echo back the thoughtSignature Gemini gave us; required by
                    // Gemini 2.5+ for replayed functionCall parts to be accepted.
                    if (tc.thoughtSignature() != null && !tc.thoughtSignature().isBlank()) {
                        part.put("thoughtSignature", tc.thoughtSignature());
                    }
                    ObjectNode funcCall = part.putObject("functionCall");
                    funcCall.put("name", tc.name());
                    funcCall.set("args", objectMapper.valueToTree(tc.arguments()));
                }
            } else if (msg.hasMedia()) {
                // Gemini is parts-shaped already: text parts as {text}, media
                // as {inline_data} with the base64 payload.
                turn.put("role", msg.role() == MessageRole.ASSISTANT ? "model" : "user");
                ArrayNode parts = turn.putArray("parts");
                for (LlmContent part : msg.parts()) {
                    ObjectNode node = parts.addObject();
                    switch (part) {
                        case LlmContent.Text t -> node.put("text", t.text());
                        case LlmContent.Image i -> inlineData(node, i.mediaType(), i.base64());
                        case LlmContent.Document d -> inlineData(node, d.mediaType(), d.base64());
                    }
                }
            } else {
                turn.put("role", msg.role() == MessageRole.ASSISTANT ? "model" : "user");
                ArrayNode parts = turn.putArray("parts");
                parts.addObject().put("text", msg.contentOrEmpty());
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode toolsNode = root.putArray("tools");
            ObjectNode toolObj = toolsNode.addObject();
            ArrayNode declarations = toolObj.putArray("functionDeclarations");
            for (ToolDefinition tool : request.tools()) {
                describeTool(declarations.addObject(), tool, "parameters", objectMapper);
            }
            ToolChoice choice = request.toolChoice();
            if (choice.type() != ToolChoice.Type.AUTO) {
                ObjectNode config = root.putObject("toolConfig").putObject("functionCallingConfig");
                config.put("mode", choice.type() == ToolChoice.Type.NONE ? "NONE" : "ANY");
                if (choice.type() == ToolChoice.Type.TOOL) {
                    config.putArray("allowedFunctionNames").add(choice.name());
                }
            }
        }

        return root;
    }

    /** An {@code inline_data} part: the media's type and base64 payload. */
    private static void inlineData(ObjectNode part, String mediaType, String base64) {
        ObjectNode data = part.putObject("inline_data");
        data.put("mime_type", mediaType);
        data.put("data", base64);
    }
}
