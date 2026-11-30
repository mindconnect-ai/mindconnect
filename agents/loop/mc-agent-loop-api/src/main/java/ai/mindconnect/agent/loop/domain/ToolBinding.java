package ai.mindconnect.agent.loop.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One tool an agent may use, and how this agent uses it. It is what a tool
 * factory is asked to make a tool for, so the readers below are the ones a
 * factory needs; they read {@link #metadata()} under the keys an agent's
 * definition stores, so a stored agent reads the same as before they existed.
 *
 * @param deferred whether the tool is held back until the agent searches for
 *                 it. An agent with many tools would otherwise carry every
 *                 definition in every model call; what it can find stays
 *                 exactly what its definition names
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

    public ToolBinding {
        metadata = Map.copyOf(metadata);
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
