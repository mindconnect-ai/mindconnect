package ai.mindconnect.agent.loop.adapter.llm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.domain.ThinkingBlock;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;

/**
 * A prompt as a request to the LLM gateway: its history as the model reads it, its tools, and the
 * agent's model settings — which config, how warm, how long, how hard to think.
 */
final class LlmChatGatewayRequestMapper {

    private LlmChatGatewayRequestMapper() {
    }

    /**
     * @param defaultConfig the config for settings that name no model; {@code null}
     *                      leaves it to the gateway
     */
    static LlmChatGatewayRequest request(LlmPrompt prompt, String defaultConfig, MediaParts mediaParts) {
        ModelSettings settings = prompt.modelSettings();
        List<LlmMessage> messages = new ArrayList<>();
        if (!prompt.instructions().isBlank()) {
            messages.add(LlmMessage.system(prompt.instructions()));
        }
        // The history is final here, after every hook and memory window: the one place to pair it for the model.
        TurnHistory.asModelReadsIt(prompt.history())
                .forEach(message -> llmMessage(message, mediaParts).ifPresent(messages::add));
        List<ToolDefinition> tools = prompt.tools().stream()
                .map(tool -> ToolDefinition.of(tool.name(), tool.description(), tool.parametersSchema()))
                .toList();
        Map<String, Object> additional = new LinkedHashMap<>(settings.extra());
        if (settings.reasoningEffort() != null) {
            additional.put("reasoning_effort", settings.reasoningEffort());
        }
        // An unset temperature or output limit stays null: the gateway takes the LLM config's.
        return new LlmChatGatewayRequest(settings.model() != null ? settings.model() : defaultConfig, messages, tools,
                toolChoice(prompt), settings.temperature(), settings.maxOutputTokens(), additional);
    }

    /** The prompt's tool choice in the gateway's words, which name the same choices. */
    private static ToolChoice toolChoice(LlmPrompt prompt) {
        return new ToolChoice(ToolChoice.Type.valueOf(prompt.toolChoice().type().name()), prompt.toolChoice().name());
    }

    /** One history message as the model reads it; a marker and what a call asks somebody outside are not among what the pairing hands on. */
    private static Optional<LlmMessage> llmMessage(TurnMessage message, MediaParts mediaParts) {
        return switch (message.type()) {
            case USER -> Optional.of(LlmMessage.user(message.content().stream()
                    .map(part -> mediaParts.llmContent(part, message)).toList()));
            case ASSISTANT -> Optional.of(LlmMessage.assistant(message.text()));
            case TOOL_CALL -> Optional.of(LlmMessage.assistantWithToolCalls(thinkingBlocks(message), toolCalls(message))
                    .withText(message.text().isBlank() ? null : message.text()));
            case TOOL_RESULT -> Optional.of(LlmMessage.tool(
                    String.valueOf(message.callId().orElse(null)), message.text()));
            case TOOL_DISPATCHED, INTERRUPTION -> Optional.empty();
        };
    }

    @SuppressWarnings("unchecked")
    private static List<ToolCall> toolCalls(TurnMessage message) {
        Map<String, String> signatures =
                (Map<String, String>) message.metadata().getOrDefault(LlmChatModelGateway.THOUGHT_SIGNATURES, Map.of());
        return message.toolCalls().stream()
                .map(call -> new ToolCall(call.callId(), call.toolName(), call.arguments(),
                        signatures.get(call.callId())))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static List<ThinkingBlock> thinkingBlocks(TurnMessage message) {
        List<Map<String, String>> stored =
                (List<Map<String, String>>) message.metadata().getOrDefault(TurnMessage.THINKING_BLOCKS, List.of());
        return stored.stream()
                .map(block -> new ThinkingBlock(block.get("type"), block.get("text"),
                        block.get("data"), block.get("signature")))
                .toList();
    }
}
