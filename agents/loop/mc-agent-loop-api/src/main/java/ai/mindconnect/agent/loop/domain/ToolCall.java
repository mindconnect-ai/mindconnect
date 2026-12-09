package ai.mindconnect.agent.loop.domain;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One call the model asked for: under which name, with which arguments, and which tool that name
 * stands for. The same value stands in a message, travels in a task's payload and reaches the tool;
 * what a tool needs beyond it — for whom, where — it gets when it is made, so a tool in a bare loop
 * and one in a session read the same call. Arguments may hold {@code null} values, as JSON does.
 *
 * @param toolName the name the model called, the one it was offered
 * @param tool     the tool that name stands for, settled when the call is taken against the offer
 *                 ({@link #withTool}); a call made or stored without it stands for its own name
 */
public record ToolCall(String callId, String toolName, Map<String, Object> arguments, String tool) {

    public ToolCall {
        arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        tool = tool == null || tool.isBlank() ? toolName : tool;
    }

    /** A call as the model asks for it, before anybody said which tool its name stands for. */
    public static ToolCall of(String callId, String toolName, Map<String, Object> arguments) {
        return new ToolCall(callId, toolName, arguments, null);
    }

    /** This call standing for {@code tool}, the tool its name was offered for. */
    public ToolCall withTool(String tool) {
        return new ToolCall(callId, toolName, arguments, tool);
    }

    /** This call with other arguments, for the same tool under the same name. */
    public ToolCall withArguments(Map<String, Object> arguments) {
        return new ToolCall(callId, toolName, arguments, tool);
    }

    /**
     * The arguments in a form to compare by: every number as one {@link BigDecimal}, nested lists and
     * maps alike. Two calls the same JSON would write have equal canonical arguments, however their
     * numbers were read back — {@code 3} as an {@code Integer} from the model, as a {@code Long} from a store.
     */
    public Map<String, Object> canonicalArguments() {
        return canonicalMap(arguments);
    }

    private static Map<String, Object> canonicalMap(Map<?, ?> map) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        map.forEach((key, value) -> canonical.put(String.valueOf(key), canonical(value)));
        return canonical;
    }

    private static Object canonical(Object value) {
        return switch (value) {
            case null -> null;
            case Double number when number.isNaN() || number.isInfinite() -> number;
            case Float number when number.isNaN() || number.isInfinite() -> number;
            case Number number -> new BigDecimal(number.toString()).stripTrailingZeros();
            case Map<?, ?> map -> canonicalMap(map);
            case Collection<?> items -> items.stream().map(ToolCall::canonical).toList();
            case Object[] items -> Arrays.stream(items).map(ToolCall::canonical).toList();
            default -> value;
        };
    }
}
