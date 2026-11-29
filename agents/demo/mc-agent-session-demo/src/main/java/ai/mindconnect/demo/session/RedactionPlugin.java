package ai.mindconnect.demo.session;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.ModelCall;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Keeps personal data from the model, around {@code SessionHook.MODEL_CALL} — every call the session
 * makes, the turn's rounds as well as the session title and a summary of the history. The prompt goes
 * out with the given names, the session owner's name, e-mail addresses and phone numbers replaced by
 * placeholders — in the instructions, in every message and in the arguments of earlier tool calls,
 * however deep. The answer comes back with the originals put in again, in its text and in the
 * arguments of the tool calls it asks for, so tools and the session see the originals; so do the
 * pieces of text streamed while the model writes. Names cannot be found by a pattern, so the plugin
 * is told them.
 *
 * <p>A placeholder stands for the same value all session long, and each session has its own. A piece
 * streamed may end in the middle of a placeholder: such a tail is held back until the next piece shows
 * whether it is one, and handed on with the originals then — or when the call is over.
 *
 * <p>What it does not do: the model's thinking, where a provider streams it, is handed on as the model
 * wrote it, with placeholders. The placeholders live in this process; a session continued after a
 * restart numbers them anew, which the model cannot tell, since every call is redacted afresh from the
 * originals the session keeps.
 */
final class RedactionPlugin implements Plugin {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d /-]{6,}\\d");
    /** What the start of a placeholder can look like, before its closing bracket has come. */
    private static final Pattern PLACEHOLDER_START = Pattern.compile("\\[[A-Z]*(_\\d*)?");

    private final List<String> names;
    /** Per session: placeholder to original. */
    private final Map<SessionId, Map<String, String>> originals = new ConcurrentHashMap<>();
    private volatile String lastUserMessage = "";

    /** @param names the names to keep from the model, beside the session owner's */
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
            Placeholders placeholders = new Placeholders(call.context().session());
            LlmPrompt prompt = call.prompt();
            LlmPrompt redacted = new LlmPrompt(prompt.modelSettings(), placeholders.redact(prompt.instructions()),
                    prompt.tool(), prompt.history().stream().map(message -> changed(message, placeholders::redact)).toList());
            if (ModelCall.TURN.equals(call.purpose())) {
                redacted.history().stream().filter(message -> message.type() == TurnMessage.Type.USER)
                        .reduce((first, second) -> second).ifPresent(message -> lastUserMessage = message.text());
            }
            RestoringListener streamed = new RestoringListener(call.listener(), placeholders);
            LlmAnswer answer;
            try {
                answer = next.apply(call.with(redacted).with(streamed));
            } finally {
                streamed.flush();
            }
            return answer.withMessages(answer.message().stream()
                    .map(message -> changed(message, placeholders::restore)).toList());
        });
    }

    /** The last user message of a turn as the model was sent it. */
    String lastUserMessage() {
        return lastUserMessage;
    }

    /** The placeholders of one session, for one call: what is replaced, and by what. */
    private final class Placeholders {

        private final Map<String, String> known;
        private final List<String> secret;

        Placeholders(Session session) {
            known = originals.computeIfAbsent(session.id(), id -> new LinkedHashMap<>());
            List<String> all = new ArrayList<>(names);
            // A program without users runs every session as the local user, whose id is no name.
            if (session.userId() != null && !session.userId().equals(SessionSpec.LOCAL_USER)) {
                all.add(session.userId().value());
            }
            secret = List.copyOf(all);
        }

        String redact(String text) {
            synchronized (known) {
                for (String name : secret) {
                    text = text.replace(name, placeholder("NAME", name));
                }
                text = replace(EMAIL, "EMAIL", text);
                return replace(PHONE, "PHONE", text);
            }
        }

        String restore(String text) {
            synchronized (known) {
                for (Map.Entry<String, String> entry : known.entrySet()) {
                    text = text.replace(entry.getKey(), entry.getValue());
                }
                return text;
            }
        }

        private String replace(Pattern pattern, String kind, String text) {
            return pattern.matcher(text).replaceAll(found -> Matcher.quoteReplacement(placeholder(kind, found.group())));
        }

        private String placeholder(String kind, String original) {
            String placeholder = known.entrySet().stream().filter(entry -> entry.getValue().equals(original))
                    .map(Map.Entry::getKey).findFirst().orElse("[" + kind + "_" + (known.size() + 1) + "]");
            known.put(placeholder, original);
            return placeholder;
        }
    }

    /**
     * Hands the streamed text on with the originals put in again. What may be the start of a
     * placeholder split across two pieces is held back until it is complete, or clearly none.
     */
    private static final class RestoringListener implements Consumer<TurnStreamEvent> {

        private final Consumer<TurnStreamEvent> next;
        private final Placeholders placeholders;
        private final StringBuilder held = new StringBuilder();

        RestoringListener(Consumer<TurnStreamEvent> next, Placeholders placeholders) {
            this.next = next;
            this.placeholders = placeholders;
        }

        @Override
        public void accept(TurnStreamEvent event) {
            if (!(event instanceof TurnStreamEvent.TextDelta delta)) {
                next.accept(event);
                return;
            }
            held.append(delta.text());
            int open = held.lastIndexOf("[");
            boolean placeholderUnderway = open >= 0 && held.indexOf("]", open) < 0
                    && PLACEHOLDER_START.matcher(held.substring(open)).matches();
            int ready = placeholderUnderway ? open : held.length();
            if (ready > 0) {
                next.accept(new TurnStreamEvent.TextDelta(placeholders.restore(held.substring(0, ready))));
                held.delete(0, ready);
            }
        }

        /** Hands on what is still held back: the call is over, nothing more comes. */
        void flush() {
            if (!held.isEmpty()) {
                next.accept(new TurnStreamEvent.TextDelta(placeholders.restore(held.toString())));
                held.setLength(0);
            }
        }
    }

    /** The message with {@code change} applied to its text parts and to every text in the arguments of its tool calls. */
    private static TurnMessage changed(TurnMessage message, UnaryOperator<String> change) {
        List<ToolCall> toolCalls = message.toolCalls().stream().map(call -> {
            Map<String, Object> arguments = new LinkedHashMap<>(call.arguments());
            arguments.replaceAll((key, value) -> changed(value, change));
            return new ToolCall(call.callId(), call.toolName(), arguments);
        }).toList();
        List<ContentPart> content = message.content().stream()
                .map(part -> part instanceof ContentPart.Text text ? new ContentPart.Text(change.apply(text.text())) : part)
                .toList();
        return new TurnMessage(message.id(), message.turnId(), message.type(), content, toolCalls, message.metadata());
    }

    /** A value of tool-call arguments with {@code change} applied to every text in it, in lists and maps too. */
    private static Object changed(Object value, UnaryOperator<String> change) {
        if (value instanceof String text) {
            return change.apply(text);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> changed = new LinkedHashMap<>();
            map.forEach((key, inner) -> changed.put(key, changed(inner, change)));
            return changed;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(inner -> changed(inner, change)).toList();
        }
        return value;
    }
}
