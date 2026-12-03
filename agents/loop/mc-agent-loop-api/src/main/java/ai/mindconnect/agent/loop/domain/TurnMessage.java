package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The one message the loop knows: what a conversation holds and what a round
 * produces are the same type. A message a round produced carries no
 * {@code id} and no {@code turnId} yet: the loop puts it into its turn
 * ({@link #inTurn}), the {@code TurnJournal} assigns the id, and what that
 * hands back is the stored message ({@link #stored}).
 *
 * <p>Nothing here is a wire or storage format. The content is a list of
 * typed parts ({@link ContentPart}) — text, and the images, audio and
 * documents a multimodal model reads next to it. Tool calls are structured
 * ({@link ToolCall}), a tool result's content is the plain output; which
 * JSON a store or a provider wants is the adapter's business.
 *
 * <p>The factories encode the metadata contract {@link TurnHistory} pairs the
 * calls of a turn on: {@code callId} on {@link Type#TOOL_DISPATCHED} and
 * {@link Type#TOOL_RESULT}, {@code callIds} on {@link Type#TOOL_CALL}. An
 * adapter that maps stored messages into this type must fill those keys.
 * The loop adds its own: {@code inputTokens} and {@code outputTokens} on the
 * message a model call produced, with {@code cachedInputTokens} and
 * {@code reasoningTokens} where not zero ({@link #withUsage}), from which a turn's
 * progress is counted. The model gateway names the model that answered:
 * {@code llmConfigName} and {@code modelName} ({@link #withModel}), what a
 * usage is priced by. Beyond them the metadata is the adapter's to extend —
 * reasoning blocks a provider wants back, measured durations.
 *
 * @param id        the store's id of this message; {@code null} until stored
 * @param turnId    the turn that wrote this message — the request id of
 *                  that turn; {@code null} on a message no turn has taken
 *                  yet. A user message with the id of the turn already
 *                  open continues that turn instead of opening one
 * @param content   the parts in the order they were said; empty for a
 *                  message that says nothing itself (a dispatch marker, a
 *                  bare tool-call request)
 * @param toolCalls the calls a {@link Type#TOOL_CALL} message requests; empty
 *                  for every other type
 */
public record TurnMessage(
        String id,
        TurnId turnId,
        Type type,
        List<ContentPart> content,
        List<ToolCall> toolCalls,
        Map<String, Object> metadata
) {

    /** Metadata key under which the model gateway keeps the reasoning blocks a provider wants back. */
    public static final String THINKING_BLOCKS = "llm.thinkingBlocks";

    private static final String CALL_ID = "callId";
    private static final String TOOL_NAME = "toolName";
    private static final String FAILED = "failed";

    /** What a message is — sender and kind in one, as far as the loop tells them apart. */
    public enum Type {

        /** What the user said. Opens a turn, and with it a new episode of tool calls. */
        USER,

        /** The model's answer text. */
        ASSISTANT,

        /** The model requests tool calls: {@link TurnMessage#toolCalls()}. */
        TOOL_CALL,

        /**
         * Marker: execution of {@code metadata.callId} has started — written
         * BEFORE the executor is asked, so a resume can tell "never ran" from
         * "may have run" and a non-idempotent tool is not run twice.
         */
        TOOL_DISPATCHED,

        /** Result of {@code metadata.callId}; {@code metadata.failed} says whether it worked. */
        TOOL_RESULT
    }

    public TurnMessage {
        content = List.copyOf(content);
        toolCalls = List.copyOf(toolCalls);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /** What the user said — text, and the media sent with it. */
    public static TurnMessage user(List<ContentPart> content) {
        return new TurnMessage(null, null, Type.USER, content, List.of(), Map.of());
    }

    /** A user message that is plain text. */
    public static TurnMessage user(String text) {
        return user(textPart(text));
    }

    /** The agent's (final) answer text. */
    public static TurnMessage assistant(String text) {
        return new TurnMessage(null, null, Type.ASSISTANT, textPart(text), List.of(), Map.of());
    }

    /** The assistant turn that requested tool calls. */
    public static TurnMessage toolCalls(List<ToolCall> calls) {
        return new TurnMessage(null, null, Type.TOOL_CALL, List.of(), calls,
                Map.of("callIds", calls.stream().map(ToolCall::callId).toList()));
    }

    /** Marker: {@code callId} is being executed — persisted BEFORE the executor is asked. */
    public static TurnMessage dispatched(String callId) {
        return new TurnMessage(null, null, Type.TOOL_DISPATCHED, List.of(), List.of(), Map.of(CALL_ID, callId));
    }

    /** Result of one tool call; {@code failed} lets the model react to errors. */
    public static TurnMessage toolResult(String callId, String toolName, String output, boolean failed) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(CALL_ID, callId);
        if (toolName != null) metadata.put(TOOL_NAME, toolName);
        metadata.put(FAILED, failed);
        return new TurnMessage(null, null, Type.TOOL_RESULT, textPart(output == null ? "" : output),
                List.of(), metadata);
    }

    /** The call a dispatch marker or a tool result belongs to; empty on other messages. */
    public Optional<String> callId() {
        return Optional.ofNullable(metadata.get(CALL_ID)).map(String::valueOf);
    }

    /** The tool whose result this is; empty where the message does not name it. */
    public Optional<String> toolName() {
        return metadata.get(TOOL_NAME) instanceof String name ? Optional.of(name) : Optional.empty();
    }

    /** Whether this tool result tells of a call that failed. */
    public boolean failed() {
        return Boolean.TRUE.equals(metadata.get(FAILED));
    }

    /**
     * The text of the content — its text parts joined in order. Media parts
     * contribute nothing; a message that is only an image has empty text.
     */
    public String text() {
        return content.stream()
                .filter(ContentPart.Text.class::isInstance)
                .map(part -> ((ContentPart.Text) part).text())
                .collect(Collectors.joining("\n"));
    }

    /** Copy with one metadata entry added — e.g. the measured {@code durationMs}. */
    public TurnMessage with(String key, Object value) {
        Map<String, Object> extended = new LinkedHashMap<>(metadata);
        extended.put(key, value);
        return new TurnMessage(id, turnId, type, content, toolCalls, extended);
    }

    /**
     * Copy that says {@code text} instead: the text parts give way to one text part where the first
     * of them stood, at the end where there was none. Id, turn, tool calls, metadata and the media
     * parts stay — what a guard or a hook that rewrites a message must not lose.
     */
    public TurnMessage withText(String text) {
        List<ContentPart> changed = new ArrayList<>();
        boolean placed = false;
        for (ContentPart part : content) {
            if (!(part instanceof ContentPart.Text)) {
                changed.add(part);
            } else if (!placed) {
                changed.add(new ContentPart.Text(text));
                placed = true;
            }
        }
        if (!placed) {
            changed.add(new ContentPart.Text(text));
        }
        return withContent(changed);
    }

    /** Copy with these parts instead; id, turn, tool calls and metadata stay. */
    public TurnMessage withContent(List<ContentPart> changed) {
        return new TurnMessage(id, turnId, type, changed, toolCalls, metadata);
    }

    /** Copy that requests these calls instead; id, turn, content and metadata stay. */
    public TurnMessage withToolCalls(List<ToolCall> changed) {
        return new TurnMessage(id, turnId, type, content, changed, metadata);
    }

    /** Copy as part of the turn that writes it. */
    public TurnMessage inTurn(TurnId turnId) {
        return new TurnMessage(id, turnId, type, content, toolCalls, metadata);
    }

    /** Copy as the journal stored it: with the id only the store assigns. */
    public TurnMessage stored(String id) {
        return new TurnMessage(id, turnId, type, content, toolCalls, metadata);
    }

    /**
     * Copy that says what the model call that produced this message cost. The cached and
     * the reasoning share are written only where they are not zero.
     */
    public TurnMessage withUsage(Usage usage) {
        TurnMessage counted = with("inputTokens", usage.inputTokens()).with("outputTokens", usage.outputTokens());
        if (usage.cachedInputTokens() != 0) counted = counted.with("cachedInputTokens", usage.cachedInputTokens());
        return usage.reasoningTokens() == 0 ? counted : counted.with("reasoningTokens", usage.reasoningTokens());
    }

    /**
     * What the model call that produced this message cost; empty on a
     * message no model call produced. Reads any number: a store that keeps
     * metadata as JSON gives back an {@code Integer} for a small {@code long}.
     * A share the message does not carry is zero.
     */
    public Optional<Usage> usage() {
        if (metadata.get("inputTokens") instanceof Number input
                && metadata.get("outputTokens") instanceof Number output) {
            return Optional.of(new Usage(input.longValue(), output.longValue(),
                    count("cachedInputTokens"), count("reasoningTokens")));
        }
        return Optional.empty();
    }

    private long count(String key) {
        return metadata.get(key) instanceof Number number ? number.longValue() : 0;
    }

    /**
     * Copy that names the model whose call produced this message: the model
     * configuration the call was routed by, and the model the provider was
     * asked for. A name that is {@code null} is left out.
     */
    public TurnMessage withModel(String llmConfigName, String modelName) {
        TurnMessage named = llmConfigName == null ? this : with("llmConfigName", llmConfigName);
        return modelName == null ? named : named.with("modelName", modelName);
    }

    /**
     * The model configuration the call that produced this message was routed
     * by; empty where the message does not name it.
     */
    public Optional<String> llmConfigName() {
        return metadata.get("llmConfigName") instanceof String name ? Optional.of(name) : Optional.empty();
    }

    /** The model the provider was asked for in the call that produced this message; empty where not named. */
    public Optional<String> modelName() {
        return metadata.get("modelName") instanceof String name ? Optional.of(name) : Optional.empty();
    }

    /**
     * Copy that says the turn reached its round cap of {@code maxRounds} and gave this answer in a
     * last model call that could call no tool; kept with the message, so a reload shows it.
     */
    public TurnMessage atRoundCap(int maxRounds) {
        return with("roundCap", maxRounds);
    }

    /** The round cap this answer was given at; empty for an answer given before the turn reached it. */
    public Optional<Integer> roundCap() {
        return metadata.get("roundCap") instanceof Number cap ? Optional.of(cap.intValue()) : Optional.empty();
    }

    private static List<ContentPart> textPart(String text) {
        return List.of(new ContentPart.Text(text));
    }
}
