package ai.mindconnect.agent.loop.domain;

import java.time.Duration;
import java.time.Instant;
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
 * What a call asks somebody outside is a message too ({@link Type#INTERRUPTION}),
 * and the answer is written onto it: the journal keeps it, no model reads it
 * ({@link TurnHistory#asModelReadsIt}).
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
    private static final String ARGUMENTS = "arguments";
    private static final String KIND = "kind";
    private static final String DETAILS = "details";
    private static final String ANSWER = "answer";
    private static final String ANSWER_ID = "answerId";
    private static final String ANSWERED_AT = "answeredAt";
    private static final String TIMED_OUT = "timedOut";
    private static final String DURATION_MS = "durationMs";

    /** What a message is — sender and kind in one, as far as the loop tells them apart. */
    public enum Type {

        /** What the user said. Opens a turn, and with it a new episode of tool calls. */
        USER,

        /** The model's answer text. */
        ASSISTANT,

        /** The model requests tool calls: {@link TurnMessage#toolCalls()}. */
        TOOL_CALL,

        /**
         * Marker: {@code metadata.callId} is handed to the executor — written
         * BEFORE the executor is asked, so a resume can tell "never ran" from
         * "may have run" and a non-idempotent tool is not run twice. Written
         * again when a call that asked is handed on with its answer.
         */
        TOOL_DISPATCHED,

        /** Result of {@code metadata.callId}; {@code metadata.failed} says whether it worked. */
        TOOL_RESULT,

        /**
         * The call {@code metadata.callId} asks somebody outside before it goes on: {@code metadata.kind}
         * says what, {@code metadata.details} what whoever answers needs to know. Open until its
         * answer is written onto it: {@code metadata.answer} as it was given, {@code metadata.answeredAt}
         * when, {@code metadata.timedOut} whether nobody gave it in time, {@code metadata.answerId}
         * which giving of an answer it was. The answered message keeps its id: told again under
         * that id, it replaces the open one told before. Never sent to a model
         * ({@link TurnHistory#asModelReadsIt}).
         *
         * <p>Whoever runs the call writes one for each question of it, through its
         * {@code ToolCallListener}; whoever answers writes the answer onto it
         * ({@link InterruptionAnswer#writeOnto}) — {@code AgentLoop.resume} for a bare loop,
         * {@code TurnService.submitResume} for a session.
         */
        INTERRUPTION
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

    /**
     * What the call asks somebody outside; the content stays empty, the question is in the metadata, with the
     * call's arguments, so the message alone tells the call as the open interruptions do. Arguments the details
     * hold already, as an approval's do, are not kept twice.
     *
     * @param call    the call that asks
     * @param kind    what is asked ({@link Interruption#kind()})
     * @param details what whoever answers needs to know ({@link Interruption#details()})
     */
    public static TurnMessage interruption(ToolCall call, String kind, Map<String, Object> details) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(CALL_ID, call.callId());
        metadata.put(TOOL_NAME, call.toolName());
        if (!call.arguments().isEmpty() && !call.arguments().equals(details.get(Interruption.ARGUMENTS))) {
            metadata.put(ARGUMENTS, new LinkedHashMap<>(call.arguments()));
        }
        metadata.put(KIND, kind);
        metadata.put(DETAILS, Map.copyOf(details));
        return new TurnMessage(null, null, Type.INTERRUPTION, List.of(), List.of(), metadata);
    }

    /**
     * Copy of an {@link Type#INTERRUPTION} with its answer written onto it; the message itself
     * where it has an answer already, so the first answer is the one that counts. Whoever answers
     * applies it to the message as the store holds it, in the store's one step of changing a message
     * ({@link InterruptionAnswer#writeOnto}).
     *
     * @param answerId names this giving of the answer: whoever gave it reads it back from the
     *                 stored message ({@link #interruptionAnswerId()}) where its answer is the one
     *                 that counts, also beside an equal answer given at the same moment
     * @param at       when the answer was given
     * @param timedOut whether the answer is the time limit's, given because nobody answered
     */
    public TurnMessage withInterruptionAnswer(String answerId, InterruptionAnswer answer, Instant at, boolean timedOut) {
        if (metadata.containsKey(ANSWER)) {
            return this;
        }
        Map<String, Object> answered = new LinkedHashMap<>(metadata);
        answered.put(ANSWER, answer.answer());
        answered.put(ANSWER_ID, answerId);
        answered.put(ANSWERED_AT, at.toString());
        answered.put(TIMED_OUT, timedOut);
        return withMetadata(answered);
    }

    /** What an {@link Type#INTERRUPTION} asks; empty on other messages. */
    public Optional<String> interruptionKind() {
        return type == Type.INTERRUPTION && metadata.get(KIND) instanceof String kind ? Optional.of(kind) : Optional.empty();
    }

    /**
     * The call an {@link Type#INTERRUPTION} is asked by, with its arguments — those the details hold where they
     * hold them; empty on other messages. A question stored before the arguments were kept with it has none.
     */
    @SuppressWarnings("unchecked")
    public Optional<ToolCall> interruptionCall() {
        if (type != Type.INTERRUPTION || callId().isEmpty()) return Optional.empty();
        Object kept = metadata.containsKey(ARGUMENTS) ? metadata.get(ARGUMENTS) : interruptionDetails().get(Interruption.ARGUMENTS);
        Map<String, Object> arguments = kept instanceof Map<?, ?> given ? (Map<String, Object>) given : Map.of();
        return Optional.of(ToolCall.of(callId().get(), toolName().orElse(null), arguments));
    }

    /** What whoever answers an {@link Type#INTERRUPTION} needs to know; empty on other messages. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> interruptionDetails() {
        return type == Type.INTERRUPTION && metadata.get(DETAILS) instanceof Map<?, ?> details
                ? (Map<String, Object>) details : Map.of();
    }

    /** The answer an {@link Type#INTERRUPTION} was given, named by its call; empty while it is open, and on other messages. */
    @SuppressWarnings("unchecked")
    public Optional<InterruptionAnswer> interruptionAnswer() {
        return type == Type.INTERRUPTION && metadata.get(ANSWER) instanceof Map<?, ?> answer
                ? callId().map(callId -> new InterruptionAnswer(callId, (Map<String, Object>) answer)) : Optional.empty();
    }

    /**
     * Which giving of an answer the answer of this {@link Type#INTERRUPTION} was
     * ({@link #withInterruptionAnswer}); empty while it is open, and on other messages.
     */
    public Optional<String> interruptionAnswerId() {
        return type == Type.INTERRUPTION && metadata.get(ANSWER_ID) instanceof String answerId
                ? Optional.of(answerId) : Optional.empty();
    }

    /** When an {@link Type#INTERRUPTION} was answered; empty while it is open, and on other messages. */
    public Optional<Instant> interruptionAnsweredAt() {
        return type == Type.INTERRUPTION && metadata.get(ANSWERED_AT) instanceof String at
                ? Optional.of(Instant.parse(at)) : Optional.empty();
    }

    /**
     * Whether the answer of this {@link Type#INTERRUPTION} is the time limit's, given because nobody
     * answered; {@code false} while it is open, and on other messages.
     */
    public boolean interruptionTimedOut() {
        return type == Type.INTERRUPTION && Boolean.TRUE.equals(metadata.get(TIMED_OUT));
    }

    /**
     * The call a dispatch marker, a tool result or an interruption belongs to; empty on other
     * messages.
     */
    public Optional<String> callId() {
        return Optional.ofNullable(metadata.get(CALL_ID)).map(String::valueOf);
    }

    /** The tool whose result or interruption this is; empty where the message does not name it. */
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

    /** Copy with one metadata entry added. */
    public TurnMessage with(String key, Object value) {
        Map<String, Object> extended = new LinkedHashMap<>(metadata);
        extended.put(key, value);
        return withMetadata(extended);
    }

    /** Copy with this metadata instead; id, turn, content and tool calls stay. */
    public TurnMessage withMetadata(Map<String, Object> changed) {
        return new TurnMessage(id, turnId, type, content, toolCalls, changed);
    }

    /**
     * Copy of a tool result that says how long its call ran, in milliseconds ({@code metadata.durationMs}):
     * the time its tool and the sub-agents it was handed to worked, without the time somebody took
     * to answer what the call asked. Never less than zero.
     */
    public TurnMessage withDuration(Duration ran) {
        return with(DURATION_MS, Math.max(0, ran.toMillis()));
    }

    /** How long the call of this tool result ran ({@link #withDuration}); empty where nobody measured it. */
    public Optional<Duration> duration() {
        return metadata.get(DURATION_MS) instanceof Number millis
                ? Optional.of(Duration.ofMillis(millis.longValue())) : Optional.empty();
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
