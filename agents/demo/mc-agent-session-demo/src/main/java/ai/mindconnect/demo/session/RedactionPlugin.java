package ai.mindconnect.demo.session;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Keeps personal data from the model, around {@code SessionHook.MODEL_CALL}: every message of the prompt
 * — the user's, the agent's, tool results — goes out with the given names, e-mail addresses and phone
 * numbers replaced by placeholders, and the answer comes back with the originals put in again, in its
 * text and in the arguments of the tool calls it asks for, so tools and the session see the originals.
 * Names cannot be found by a pattern, so the plugin is told them.
 *
 * <p>What it cannot reach: the pieces of the answer streamed to a listener while the model answers
 * carry the placeholders, since the hook sees the answer only once it is complete; and the session
 * title, which is asked of the model past this hook.
 */
final class RedactionPlugin implements Plugin {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d /-]{6,}\\d");

    private final List<String> names;
    /** Placeholder to original, the same placeholder for the same value all session long. */
    private final Map<String, String> originals = new LinkedHashMap<>();
    private volatile String lastUserMessage = "";

    RedactionPlugin(List<String> names) {
        this.names = List.copyOf(names);
    }

    @Override
    public String name() {
        return "redaction";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.around(SessionHook.MODEL_CALL, (call, next) -> {
            LlmPrompt prompt = call.prompt();
            List<TurnMessage> redacted = prompt.history().stream().map(message -> changed(message, this::redact)).toList();
            redacted.stream().filter(message -> message.type() == TurnMessage.Type.USER)
                    .reduce((first, second) -> second).ifPresent(message -> lastUserMessage = message.text());
            LlmAnswer answer = next.apply(call.with(
                    new LlmPrompt(prompt.modelSettings(), prompt.instructions(), prompt.tool(), redacted)));
            return new LlmAnswer(answer.message().stream().map(message -> changed(message, this::restore)).toList(),
                    answer.usage(), answer.truncated());
        });
    }

    /** The last user message as the model was sent it. */
    String lastUserMessage() {
        return lastUserMessage;
    }

    private synchronized String redact(String text) {
        for (String name : names) text = text.replace(name, placeholder("NAME", name));
        text = replace(EMAIL, "EMAIL", text);
        return replace(PHONE, "PHONE", text);
    }

    private String replace(Pattern pattern, String kind, String text) {
        return pattern.matcher(text).replaceAll(found -> Matcher.quoteReplacement(placeholder(kind, found.group())));
    }

    private String placeholder(String kind, String original) {
        String placeholder = originals.entrySet().stream().filter(entry -> entry.getValue().equals(original))
                .map(Map.Entry::getKey).findFirst().orElse("[" + kind + "_" + (originals.size() + 1) + "]");
        originals.put(placeholder, original);
        return placeholder;
    }

    private synchronized String restore(String text) {
        for (Map.Entry<String, String> entry : originals.entrySet()) text = text.replace(entry.getKey(), entry.getValue());
        return text;
    }

    /** The message with {@code change} applied to its text parts and the text arguments of its tool calls. */
    private static TurnMessage changed(TurnMessage message, UnaryOperator<String> change) {
        List<ContentPart> content = message.content().stream()
                .map(part -> part instanceof ContentPart.Text text ? new ContentPart.Text(change.apply(text.text())) : part)
                .toList();
        List<ToolCall> toolCalls = message.toolCalls().stream().map(call -> {
            Map<String, Object> arguments = new LinkedHashMap<>(call.arguments());
            arguments.replaceAll((key, value) -> value instanceof String text ? change.apply(text) : value);
            return new ToolCall(call.callId(), call.toolName(), arguments);
        }).toList();
        return new TurnMessage(message.id(), message.turnId(), message.type(), content, toolCalls, message.metadata());
    }
}
