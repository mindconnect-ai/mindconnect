package ai.mindconnect.agent.loop.adapter.llm;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmProviderException;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.ThinkingBlock;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;

/**
 * The one {@link ModelGateway} on the LLM gateway, for the bare loop and the
 * session alike. The chat is the routing gateway, which finds the LLM config
 * by the model name the agent's settings carry — which provider, key and
 * endpoint stand behind it is the gateway's knowledge — or
 * {@link SingleConfigLlmChatGateway} for one chat model with the config in hand. An
 * agent whose settings name no model runs on the default config.
 *
 * <p>The stream is reassembled here: text and reasoning go out as events
 * while they arrive, tool calls and reasoning blocks are put together by
 * their index and come back as one message. A tool call's arguments are taken
 * from the gateway's report of the call, where the provider adapter has
 * already parsed them, so this module needs no JSON library of its own. What
 * a provider wants replayed on the next call — signed or encrypted reasoning,
 * a call's thought signature — rides in that message's metadata and is put
 * back when the message is sent again.
 *
 * <p>Images and documents go inline; ones the session keeps in its file store
 * are read through the {@link MediaReader}, and only for a model whose config
 * says it reads them. Every provider call is reported to the
 * {@link LlmCallTraceListener} with the request id, and the answer names the
 * config and model of the call that gave it ({@link TurnMessage#withModel}).
 */
public final class LlmChatModelGateway implements ModelGateway {

    private static final Logger log = LoggerFactory.getLogger(LlmChatModelGateway.class);
    private static final String THOUGHT_SIGNATURES = "llm.thoughtSignatures";

    private final LlmChatGateway chat;
    private final String defaultConfig;
    private final LlmCallTraceListener llmCallTraceListener;
    private final Function<String, Optional<LlmConfig>> configurations;
    private final MediaReader media;
    /** The calls underway, each with the handle that closes its connection. */
    private final Map<String, Cancellation> inFlight = new ConcurrentHashMap<>();

    /**
     * @param defaultConfig  the config an agent runs on when its model settings name none; {@code null} where
     *                       every agent names one
     * @param llmCallTraceListener         who hears every provider call; {@link LlmCallTraceListener#NONE} for nobody
     * @param configurations what the LLM configuration says of a model by its name — its context window,
     *                       the kinds of media it reads; empty where the model is not known
     * @param media          where images and documents kept in a file store are read
     */
    public LlmChatModelGateway(LlmChatGateway chat, String defaultConfig, LlmCallTraceListener llmCallTraceListener,
                               Function<String, Optional<LlmConfig>> configurations, MediaReader media) {
        this.chat = chat;
        this.defaultConfig = defaultConfig;
        this.llmCallTraceListener = llmCallTraceListener;
        this.configurations = configurations;
        this.media = media;
    }

    /**
     * The model for a bare loop: the chat and the config an agent without a
     * model runs on; no traces, no file store, no configs to ask about media.
     */
    public static LlmChatModelGateway of(LlmChatGateway chat, String defaultConfig) {
        return new LlmChatModelGateway(chat, defaultConfig, LlmCallTraceListener.NONE, model -> Optional.empty(),
                MediaReader.none());
    }

    @Override
    public LlmAnswer ask(String turnId, String sessionId, LlmPrompt prompt, TurnEventListener turnEventListener) {
        Cancellation cancellation = new Cancellation();
        inFlight.put(turnId, cancellation);
        StreamedAnswer answer = new StreamedAnswer(turnEventListener);
        // The gateway reports on a thread of its own; what it reports is handed on
        // from this one, where the turn's namespace is bound.
        List<LlmCallEvent> reported = new CopyOnWriteArrayList<>();
        try {
            chat.chatStreaming(gatewayRequest(turnId, prompt), answer::accept, cancellation, reported::add);
        } catch (RuntimeException e) {
            // A closed connection surfaces as a failed call; for a call that
            // was told to stop it is the expected end, and what arrived
            // until then is the answer.
            if (!cancellation.isCancelled()) {
                throw failed(e);
            }
            return namingTheModel(answer.interrupted(), reported);
        } finally {
            inFlight.remove(turnId);
            reported.forEach(event -> llmCallTraceListener.onCall(turnId, event));
        }
        return namingTheModel(cancellation.isCancelled() ? answer.interrupted() : answer.complete(reported), reported);
    }

    /**
     * The answer with each message naming the model that gave it — the last call the gateway reports
     * without an error, a fallback's where one answered — so that its usage can be priced later. A
     * gateway that reports no call leaves the answer as it is.
     */
    private static LlmAnswer namingTheModel(LlmAnswer answer, List<LlmCallEvent> reported) {
        return reported.stream().filter(call -> call.errorStatus() == null).reduce((earlier, later) -> later)
                .map(call -> answer.withMessages(answer.messages().stream()
                        .map(message -> message.withModel(call.llmConfigName(), call.modelName())).toList()))
                .orElse(answer);
    }

    /**
     * What a failed call is thrown as: a failure whose kind the gateway can tell — a rate limit, a
     * provider that cannot serve for now, a model nobody configured — as a {@link TurnFailedException}
     * with the gateway's own message, so the caller learns what to do; any other error the provider
     * answered, a rejected key among them, as one of no particular kind, so the caller can tell it
     * from a fault; anything else as it was thrown.
     */
    private static RuntimeException failed(RuntimeException thrown) {
        return switch (thrown) {
            case LlmProviderException limited when limited.retryable() && limited.status() == 429 -> new TurnFailedException(
                    new TurnFailure(TurnFailure.Kind.RATE_LIMITED, limited.getMessage()), limited);
            case LlmProviderException unavailable when unavailable.retryable() -> new TurnFailedException(
                    new TurnFailure(TurnFailure.Kind.MODEL_UNAVAILABLE, unavailable.getMessage()), unavailable);
            case UnknownLlmConfigException unknown -> new TurnFailedException(
                    new TurnFailure(TurnFailure.Kind.MODEL_NOT_CONFIGURED, unknown.getMessage()), unknown);
            case LlmProviderException refused -> new TurnFailedException(
                    new TurnFailure(TurnFailure.Kind.OTHER, refused.getMessage()), refused);
            default -> thrown;
        };
    }

    @Override
    public OptionalInt contextWindowTokens(ModelSettings settings) {
        return configuration(settings).map(LlmConfig::contextWindowTokens).map(OptionalInt::of)
                .orElseGet(OptionalInt::empty);
    }

    @Override
    public void cancel(String turnId) {
        Cancellation cancellation = inFlight.get(turnId);
        if (cancellation != null) {
            cancellation.cancel();
        }
    }

    private Optional<LlmConfig> configuration(ModelSettings settings) {
        String model = settings.model() != null ? settings.model() : defaultConfig;
        return model == null ? Optional.empty() : configurations.apply(model);
    }

    private LlmChatGatewayRequest gatewayRequest(String turnId, LlmPrompt prompt) {
        ModelSettings settings = prompt.modelSettings();
        List<LlmMessage> messages = new ArrayList<>();
        if (!prompt.instructions().isBlank()) {
            messages.add(LlmMessage.system(prompt.instructions()));
        }
        MediaParts mediaParts = new MediaParts(media, configuration(settings).orElse(null), turnId, prompt.tools());
        prompt.history().forEach(message -> llmMessage(message, mediaParts).ifPresent(messages::add));

        return LlmChatGatewayRequestMapper.request(settings, defaultConfig, messages, prompt.tools().stream()
                .map(tool -> ToolDefinition.of(tool.name(), tool.description(), tool.parametersSchema()))
                .toList());
    }

    /** One history message as the model reads it; empty for a marker the model never sees. */
    private static Optional<LlmMessage> llmMessage(TurnMessage message, MediaParts mediaParts) {
        return switch (message.type()) {
            case USER -> Optional.of(LlmMessage.user(message.content().stream()
                    .map(part -> mediaParts.llmContent(part, message)).toList()));
            case ASSISTANT -> Optional.of(LlmMessage.assistant(message.text()));
            case TOOL_CALL -> Optional.of(LlmMessage.assistantWithToolCalls(
                    thinkingBlocks(message), toolCalls(message)));
            case TOOL_RESULT -> Optional.of(LlmMessage.tool(
                    String.valueOf(message.callId().orElse(null)), message.text()));
            case TOOL_DISPATCHED -> Optional.empty();
        };
    }

    @SuppressWarnings("unchecked")
    private static List<ToolCall> toolCalls(TurnMessage message) {
        Map<String, String> signatures =
                (Map<String, String>) message.metadata().getOrDefault(THOUGHT_SIGNATURES, Map.of());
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

    /** One call's stream, put together chunk by chunk. */
    private final class StreamedAnswer {
        private final TurnEventListener turnEventListener;
        private final StringBuilder text = new StringBuilder();
        private final Map<Integer, PartialToolCall> toolCalls = new TreeMap<>();
        private final Map<Integer, PartialThinkingBlock> thinking = new TreeMap<>();
        private Usage usage = Usage.ZERO;
        private boolean truncated;

        StreamedAnswer(TurnEventListener turnEventListener) {
            this.turnEventListener = turnEventListener;
        }

        void accept(LlmChatStreamChunk chunk) {
            switch (chunk) {
                case LlmChatStreamChunk.TextDelta delta -> {
                    text.append(delta.text());
                    turnEventListener.onEvent(new TurnStreamEvent.TextDelta(delta.text()));
                }
                case LlmChatStreamChunk.ThinkingDelta delta -> {
                    thinking.computeIfAbsent(delta.index(), index -> new PartialThinkingBlock()).feed(delta);
                    if (delta.textFragment() != null && !delta.textFragment().isEmpty()) {
                        turnEventListener.onEvent(new TurnStreamEvent.Thinking(delta.textFragment()));
                    }
                }
                case LlmChatStreamChunk.ToolCallDelta delta ->
                        toolCalls.computeIfAbsent(delta.index(), index -> new PartialToolCall()).feed(delta);
                case LlmChatStreamChunk.Done done -> {
                    usage = new Usage(done.inputTokens(), done.outputTokens(), done.cachedInputTokens(),
                            done.reasoningTokens());
                    truncated = done.finishReason() == FinishReason.LENGTH;
                }
            }
        }

        /**
         * @param reported the gateway's report of the call. Its tool calls, parsed by the provider adapter,
         *                 are the answer's; the stream adds what only it carries, a call's thought
         *                 signature. A gateway that reports none leaves the calls the stream put together.
         */
        LlmAnswer complete(List<LlmCallEvent> reported) {
            List<ToolCall> streamed = toolCalls.values().stream()
                    .map(PartialToolCall::build).flatMap(Optional::stream).toList();
            List<ToolCall> parsed = reported.stream()
                    .filter(event -> event.response() != null && event.response().toolCalls() != null)
                    .flatMap(event -> event.response().toolCalls().stream())
                    .toList();
            List<ToolCall> calls = parsed.isEmpty() ? streamed : withSignatures(parsed, streamed);
            if (calls.isEmpty()) {
                return new LlmAnswer(List.of(TurnMessage.assistant(text.toString().trim())), usage, truncated);
            }
            TurnMessage message = TurnMessage.toolCalls(calls.stream()
                    .map(call -> new ai.mindconnect.agent.loop.domain.ToolCall(call.id(), call.name(), call.arguments()))
                    .toList());
            Map<String, String> signatures = new HashMap<>();
            calls.stream().filter(call -> call.thoughtSignature() != null)
                    .forEach(call -> signatures.put(call.id(), call.thoughtSignature()));
            if (!signatures.isEmpty()) {
                message = message.with(THOUGHT_SIGNATURES, signatures);
            }
            List<Map<String, String>> replayable = thinking.values().stream()
                    .map(PartialThinkingBlock::replayable).flatMap(Optional::stream).toList();
            if (!replayable.isEmpty()) {
                message = message.with(TurnMessage.THINKING_BLOCKS, replayable);
            }
            return new LlmAnswer(List.of(message), usage, truncated);
        }

        private static List<ToolCall> withSignatures(List<ToolCall> parsed, List<ToolCall> streamed) {
            Map<String, String> signatures = new HashMap<>();
            streamed.stream().filter(call -> call.thoughtSignature() != null)
                    .forEach(call -> signatures.put(call.id(), call.thoughtSignature()));
            return parsed.stream()
                    .map(call -> call.thoughtSignature() != null || !signatures.containsKey(call.id()) ? call
                            : new ToolCall(call.id(), call.name(), call.arguments(), signatures.get(call.id())))
                    .toList();
        }

        /**
         * What a call that was told to stop had said, as cut off — text only: a tool call cut off must not run,
         * and text cut off must not pass for a whole answer, such as a summary.
         */
        LlmAnswer interrupted() {
            return text.isEmpty()
                    ? new LlmAnswer(List.of(), usage, true)
                    : new LlmAnswer(List.of(TurnMessage.assistant(text.toString().trim())), usage, true);
        }
    }

    private static final class PartialToolCall {
        private String id;
        private String name;
        private String thoughtSignature;

        void feed(LlmChatStreamChunk.ToolCallDelta delta) {
            if (delta.id() != null) id = delta.id();
            if (delta.name() != null) name = delta.name();
            if (delta.thoughtSignature() != null) thoughtSignature = delta.thoughtSignature();
        }

        /**
         * Empty for a call that never got its id or name: there is nothing to run and nothing to answer.
         * Without arguments: those come parsed in the gateway's report. Where a gateway reports none, the
         * call still runs, with none — the tool's error tells the model what was missing, a dropped call
         * would leave it without any answer.
         */
        Optional<ToolCall> build() {
            if (id == null || name == null) {
                log.warn("Discarding an incomplete tool call (id={}, name={})", id, name);
                return Optional.empty();
            }
            return Optional.of(new ToolCall(id, name, Map.of(), thoughtSignature));
        }
    }

    private static final class PartialThinkingBlock {
        private String type;
        private String signature;
        private String data;
        private final StringBuilder text = new StringBuilder();

        void feed(LlmChatStreamChunk.ThinkingDelta delta) {
            if (delta.type() != null) type = delta.type();
            if (delta.signature() != null) signature = delta.signature();
            if (delta.data() != null) data = delta.data();
            if (delta.textFragment() != null) text.append(delta.textFragment());
        }

        /**
         * The block as stored for the next call — only one a provider takes
         * back, signed or encrypted. Plain reasoning text is never sent
         * again and would only fill the conversation.
         */
        Optional<Map<String, String>> replayable() {
            if (type == null || (signature == null && data == null)) {
                return Optional.empty();
            }
            Map<String, String> block = new HashMap<>();
            block.put("type", type);
            if (!text.isEmpty()) block.put("text", text.toString());
            if (data != null) block.put("data", data);
            if (signature != null) block.put("signature", signature);
            return Optional.of(block);
        }
    }
}
