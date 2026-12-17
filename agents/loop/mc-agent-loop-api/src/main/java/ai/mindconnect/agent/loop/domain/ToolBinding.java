package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One tool an agent may use, and how this agent uses it. It is what a tool
 * factory is asked to make a tool for, so the readers below are the ones a
 * factory needs; they read {@link #metadata()} under the keys an agent's
 * definition stores.
 *
 * @param deferred whether the tool is held back until the agent searches for
 *                 it. An agent with many tools would otherwise carry every
 *                 definition in every model call; what it can find stays
 *                 exactly what its definition names. A bare loop has no
 *                 search and offers it like any other tool
 * @param metadata what this agent sets for the tool and the runtime does not
 *                 read: parameters fixed in advance, a description of its
 *                 own, whether a call has to be approved. Whoever resolves
 *                 the tool or rules on it reads its own keys
 */
public record ToolBinding(String name, boolean deferred, Map<String, Object> metadata) {

    /**
     * The key in {@link #metadata()} that says a call of this tool by this agent has to be approved:
     * {@code true}. It makes a tool that would run ask; a tool a rule denies stays denied.
     */
    public static final String NEEDS_APPROVAL = "needsApproval";
    /** The key in {@link #metadata()} of the description this agent gives the tool. */
    public static final String DESCRIPTION = "description";
    /**
     * The key in {@link #metadata()} of what this agent configures for the tool: a map whose keys the
     * tool and the registry read, such as {@code baseDir} or the parameters it fixes in advance.
     */
    public static final String OVERRIDES = "overrides";
    /** The key in {@link #metadata()} of how many characters a result of this tool may have for this agent. */
    public static final String MAX_RESULT_CHARS = "maxResultChars";
    /** The key in {@link #overrides()} of the tool behind this binding, when the binding shows it under another name. */
    public static final String TOOL = "tool";
    /** The key in {@link #overrides()} of the parameters fixed in advance: a map of name to value. */
    public static final String FIXED_PARAMETERS = "fixedParameters";
    /** The key in {@link #overrides()} of the parameters a call has to set: a list of names. */
    public static final String REQUIRED_PARAMETERS = "requiredParameters";
    /**
     * The keys of {@link #FIXED_PARAMETERS} and {@link #REQUIRED_PARAMETERS} before 0.9: still read, as
     * queued turns, seeds and hand-written agent files carry them; written over by the current ones.
     */
    private static final Map<String, String> EARLIER_OVERRIDE_KEYS = Map.of(
            FIXED_PARAMETERS, "params", REQUIRED_PARAMETERS, "requiredParams");

    public ToolBinding {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /** Whether this agent wants every call of the tool approved, whatever the tool says of itself. */
    public boolean needsApproval() {
        return Boolean.TRUE.equals(metadata.get(NEEDS_APPROVAL));
    }

    /** The description this agent gives the tool in place of the tool's own; empty when it gives none. */
    public Optional<String> description() {
        return metadata.get(DESCRIPTION) instanceof String description ? Optional.of(description) : Optional.empty();
    }

    /** What this agent configures for the tool; empty when it configures nothing. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> overrides() {
        return metadata.get(OVERRIDES) instanceof Map<?, ?> overrides ? (Map<String, Object>) overrides : Map.of();
    }

    /** How many characters a result may have for this agent; empty when the agent sets no limit of its own. */
    public OptionalInt maxResultChars() {
        return metadata.get(MAX_RESULT_CHARS) instanceof Number limit ? OptionalInt.of(limit.intValue())
                : OptionalInt.empty();
    }

    /**
     * The tool behind this binding, when the model sees it under this binding's {@link #name()} instead;
     * empty when the binding is the tool's own name. See {@link #forTool}.
     */
    public Optional<String> tool() {
        return overrides().get(TOOL) instanceof String tool && !tool.isBlank() ? Optional.of(tool) : Optional.empty();
    }

    /** The tool this binding offers: the one behind it when it shows that tool under another name, else its own name. */
    public String toolName() {
        return tool().orElse(name);
    }

    /** The parameters this agent fixes in advance, by name; none when it fixes none. See {@link #withFixedParameter}. */
    public Map<String, Object> fixedParameters() {
        if (!(override(FIXED_PARAMETERS) instanceof Map<?, ?> fixed)) {
            return Map.of();
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        fixed.forEach((parameter, value) -> parameters.put(String.valueOf(parameter), value));
        return Collections.unmodifiableMap(parameters);
    }

    /** The parameters a call of this agent has to set, in the order named; none when it requires none. */
    public List<String> requiredParameters() {
        if (!(override(REQUIRED_PARAMETERS) instanceof Iterable<?> names)) {
            return List.of();
        }
        List<String> parameters = new ArrayList<>();
        for (Object name : names) {
            String parameter = String.valueOf(name).strip();
            if (!parameter.isEmpty() && !parameters.contains(parameter)) {
                parameters.add(parameter);
            }
        }
        return List.copyOf(parameters);
    }

    /**
     * This binding as another name for {@code toolName}: the model sees the tool under this binding's
     * {@link #name()}, and the call runs {@code toolName}. So one tool can stand in an agent twice, each
     * time under its own name, with parameters fixed its own way.
     */
    public ToolBinding forTool(String toolName) {
        return withOverride(TOOL, toolName);
    }

    /**
     * This binding with the parameter {@code name} fixed to {@code value}: set before every call, over
     * whatever the model passed, and left out of the parameters the model is offered — it cannot set
     * what it never sees. Named as the tool behind the binding names it.
     */
    public ToolBinding withFixedParameter(String name, Object value) {
        Map<String, Object> fixed = new LinkedHashMap<>(fixedParameters());
        fixed.put(name, value);
        return withOverride(FIXED_PARAMETERS, fixed);
    }

    /** {@link #withFixedParameter} for several parameters at once, beside those fixed already. */
    public ToolBinding withFixedParameters(Map<String, ?> parameters) {
        Map<String, Object> fixed = new LinkedHashMap<>(fixedParameters());
        fixed.putAll(parameters);
        return withOverride(FIXED_PARAMETERS, fixed);
    }

    /**
     * This binding requiring the parameters {@code name}: the model is offered them as required, and a
     * call that leaves one out is refused before the tool runs, with a result that says which. A parameter
     * the tool does not have is not required.
     */
    public ToolBinding withRequiredParameter(String... name) {
        List<String> required = new ArrayList<>(requiredParameters());
        for (String parameter : name) {
            if (!required.contains(parameter)) {
                required.add(parameter);
            }
        }
        return withOverride(REQUIRED_PARAMETERS, required);
    }

    /** This binding showing the model a result of this tool {@code limit} characters at a time, where results are paged. */
    public ToolBinding withMaxResultChars(int limit) {
        return withMetadata(MAX_RESULT_CHARS, limit);
    }

    /** This binding with {@code value} under {@code key} in its metadata; a {@code null} value removes the key. */
    public ToolBinding withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        if (value == null) {
            changed.remove(key);
        } else {
            changed.put(key, value);
        }
        return new ToolBinding(name, deferred, changed);
    }

    /** This binding with a description of this agent's own; {@code null} leaves the tool's own. */
    public ToolBinding withDescription(String description) {
        return withMetadata(DESCRIPTION, description);
    }

    /** This binding with what this agent configures for the tool. */
    public ToolBinding withOverrides(Map<String, Object> overrides) {
        return withMetadata(OVERRIDES, overrides);
    }

    /** This binding with {@code value} under {@code key} in what it configures for the tool, the rest kept. */
    private ToolBinding withOverride(String key, Object value) {
        Map<String, Object> overrides = new LinkedHashMap<>(overrides());
        overrides.put(key, value);
        if (EARLIER_OVERRIDE_KEYS.containsKey(key)) {
            overrides.remove(EARLIER_OVERRIDE_KEYS.get(key));
        }
        return withOverrides(overrides);
    }

    /** The override under {@code key}, or under the key it had before 0.9 when only that one is there. */
    private Object override(String key) {
        Map<String, Object> overrides = overrides();
        return overrides.containsKey(key) || !EARLIER_OVERRIDE_KEYS.containsKey(key) ? overrides.get(key)
                : overrides.get(EARLIER_OVERRIDE_KEYS.get(key));
    }

    /** This binding asking for approval of every call, or leaving that to the tool and the rules. */
    public ToolBinding withNeedsApproval(boolean needsApproval) {
        return withMetadata(NEEDS_APPROVAL, needsApproval ? Boolean.TRUE : null);
    }

    public static ToolBinding of(String name) {
        return new ToolBinding(name, false, Map.of());
    }

    public static ToolBinding deferred(String name) {
        return new ToolBinding(name, true, Map.of());
    }

    public static List<ToolBinding> allOf(String... names) {
        return List.of(names).stream().map(ToolBinding::of).toList();
    }
}
