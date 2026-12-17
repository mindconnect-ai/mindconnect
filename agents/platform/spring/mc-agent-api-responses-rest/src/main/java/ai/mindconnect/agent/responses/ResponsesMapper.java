package ai.mindconnect.agent.responses;

import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.api.service.session.AnswerInterruptionRequest;
import ai.mindconnect.agent.protocol.IncompleteReason;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.ResponseStatus;
import ai.mindconnect.agent.protocol.item.ContentPart;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;
import ai.mindconnect.agent.responses.wire.ResponseDto;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Translation between the protocol's vocabulary and OpenAI's wire format.
 *
 * <p>The protocol follows the Responses API, so most of this is renaming; the
 * places that are not are commented.
 */
public final class ResponsesMapper {

    private final ObjectMapper json;
    /** The REST API's reading, for what both APIs take alike: an answer to an interruption. */
    private final ObjectMapper wire;
    private final UrlFetcher fetcher;

    /** @param fetcher fetches the URLs a request names, see {@link UrlFetcher} */
    public ResponsesMapper(ObjectMapper json, UrlFetcher fetcher) {
        this.json = json;
        this.wire = WireJson.of(json);
        this.fetcher = fetcher;
    }

    // ── Request ─────────────────────────────────────────────────────────────

    /**
     * The {@code input} field as protocol items. A client may send a bare
     * string, or the array form; both mean the same thing for the common
     * case and OpenAI's own SDKs use each.
     */
    public List<ConversationItem> toItems(JsonNode input) {
        if (input == null || input.isNull()) {
            return List.of();
        }
        if (input.isTextual()) {
            return List.of(ConversationItem.Message.user(input.asText()));
        }
        if (!input.isArray()) {
            throw new IllegalArgumentException("'input' must be a string or an array of items");
        }
        List<ConversationItem> items = new ArrayList<>();
        for (JsonNode node : input) {
            ConversationItem item = toItem(node);
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    private ConversationItem toItem(JsonNode node) {
        String type = text(node, "type");
        // A message is the default: the array form of the simple case omits
        // "type" entirely and carries only role + content.
        if (type == null || "message".equals(type)) {
            String role = text(node, "role");
            if (role != null && !role.equalsIgnoreCase("user")) {
                throw new IllegalArgumentException("Only user messages are accepted as input here; the "
                        + "conversation keeps the earlier turns — continue it with previous_response_id");
            }
            // Text, images and files, as OpenAI defines the parts; the
            // runtime attaches a file to the session and sends an image
            // with the message, so the model sees what the client sent.
            return new ConversationItem.Message(ai.mindconnect.agent.protocol.item.Role.USER, InputParts.parse(node.get("content"), fetcher));
        }
        if ("function_call_output".equals(type)) {
            return new ConversationItem.FunctionCallOutput(
                    text(node, "call_id"), text(node, "output"), false);
        }
        if ("interruption_response".equals(type)) {
            return interruptionResponse(node);
        }
        // Anything else is a shape this server does not accept as input.
        // Silently dropping it would produce an answer to a question the
        // client did not ask.
        throw new IllegalArgumentException("Input items of type '" + type + "' are not supported");
    }

    /**
     * The answer to an {@code interruption_request} of an earlier response: its id, and the answer read as
     * the interruptions resource reads it ({@code remember: "session"}).
     */
    private ConversationItem interruptionResponse(JsonNode node) {
        ObjectNode given = node.deepCopy();
        given.remove("type");
        given.remove("id");
        String id = text(node, "id");
        InterruptionAnswer answer = wire.convertValue(given, AnswerInterruptionRequest.class).toAnswer(id);
        if (!answer.decidesApproval()) {
            return ConversationItem.InterruptionResponse.reply(id, answer.text().orElse(""));
        }
        return new ConversationItem.InterruptionResponse(id, answer.approved(), answer.remember().isPresent(),
                answer.approved() ? null : answer.text().orElse(null), null);
    }

    // ── Response ────────────────────────────────────────────────────────────

    public ResponseDto toDto(Response response, String model) {
        List<ResponseDto.OutputItemDto> output = new ArrayList<>();
        for (ConversationItemRecord record : response.output()) {
            ResponseDto.OutputItemDto item = toOutputItem(record);
            if (item != null) {
                output.add(item);
            }
        }
        return new ResponseDto(
                response.id(),
                "response",
                response.createdAt() == null ? 0 : response.createdAt().getEpochSecond(),
                status(response.status()),
                model,
                output,
                response.outputText(),
                usage(response),
                response.error() == null ? null
                        : new ResponseDto.ErrorDto(response.error().code(), response.error().message()),
                incomplete(response.incompleteReason()),
                response.conversationId() == null ? null
                        : new ResponseDto.ConversationRefDto(response.conversationId()),
                response.parentResponseId(),
                response.metadata() == null || response.metadata().isEmpty() ? null : response.metadata());
    }

    /**
     * One output item. Returns {@code null} for protocol items that have no
     * OpenAI counterpart — the bookkeeping ones a client would not know what
     * to do with.
     */
    public ResponseDto.OutputItemDto toOutputItem(ConversationItemRecord record) {
        String id = record.id();
        return switch (record.item()) {
            case ConversationItem.Message message -> new ResponseDto.OutputItemDto(
                    id, "message", "completed", role(message),
                    List.of(ResponseDto.ContentPartDto.outputText(messageText(message))),
                    null, null, null, null, null, null);

            case ConversationItem.FunctionCall call -> new ResponseDto.OutputItemDto(
                    id, "function_call", "completed", null, null,
                    call.callId(), call.name(), writeArguments(call.arguments()), null, null, null);

            case ConversationItem.FunctionCallOutput out -> new ResponseDto.OutputItemDto(
                    id, "function_call_output", out.failed() ? "incomplete" : "completed", null, null,
                    out.callId(), null, null, out.output(), null, null);

            case ConversationItem.Reasoning reasoning -> new ResponseDto.OutputItemDto(
                    id, "reasoning", "completed", null, null, null, null, null, null,
                    List.of(ResponseDto.ContentPartDto.outputText(reasoning.text())), null);

            // A sub-agent call is Mindconnect's own; the nearest honest
            // rendering is a function call, so a client at least sees that
            // work was delegated and to whom.
            case ConversationItem.AgentCall agentCall -> new ResponseDto.OutputItemDto(
                    id, "function_call", "completed", null, null,
                    agentCall.callId(), "run_agent",
                    // The task text is not known for every call; the call is shown all the same.
                    writeArguments(Map.of("agent", agentCall.agentName(),
                            "input", agentCall.input() == null ? "" : agentCall.input())),
                    null, null, null);

            // A question of a call that waits for a person. OpenAI has no such item; a type of our
            // own says it, in the words of the interruptions resource.
            case ConversationItem.InterruptionRequest asked -> new ResponseDto.OutputItemDto(
                    null, "interruption_request", null, null, null, null, null, null, null, null,
                    new ResponseDto.InterruptionRequestDto(asked.requestId(), asked.kind(), asked.toolName(),
                            asked.details()));

            default -> null;
        };
    }

    private String messageText(ConversationItem.Message message) {
        StringBuilder text = new StringBuilder();
        for (ContentPart part : message.content()) {
            if (part instanceof ContentPart.Text t) {
                text.append(t.text());
            }
        }
        return text.toString();
    }

    private String role(ConversationItem.Message message) {
        return message.role() == null ? "assistant" : message.role().name().toLowerCase(java.util.Locale.ROOT);
    }

    /** OpenAI sends arguments as a JSON *string*, not as an object. */
    private String writeArguments(Map<String, Object> arguments) {
        try {
            return json.writeValueAsString(arguments == null ? new LinkedHashMap<>() : arguments);
        } catch (Exception e) {
            return "{}";
        }
    }

    private ResponseDto.UsageDto usage(Response response) {
        var usage = response.usage();
        if (usage == null) {
            return null;
        }
        return new ResponseDto.UsageDto(usage.inputTokens(), usage.outputTokens(),
                usage.inputTokens() + usage.outputTokens());
    }

    public static String status(ResponseStatus status) {
        if (status == null) {
            return "in_progress";
        }
        return switch (status) {
            case QUEUED -> "queued";
            case IN_PROGRESS -> "in_progress";
            case COMPLETED -> "completed";
            case INCOMPLETE -> "incomplete";
            case FAILED -> "failed";
            case CANCELLED -> "cancelled";
        };
    }

    /**
     * OpenAI knows {@code max_output_tokens} and {@code content_filter}. {@code max_output_tokens} means the same
     * here; the round cap has no counterpart — OpenAI's {@code max_tool_calls} is a request parameter that counts
     * built-in tool calls, not an incomplete reason, and a round is a model call, not a tool call — so it keeps its
     * own name, {@code max_rounds}, as the session stream says it. A client that does not recognise it still sees
     * that the response is incomplete and why, which is better than a wrong familiar word.
     */
    private ResponseDto.IncompleteDetailsDto incomplete(IncompleteReason reason) {
        if (reason == null) {
            return null;
        }
        return new ResponseDto.IncompleteDetailsDto(reason.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }
}
