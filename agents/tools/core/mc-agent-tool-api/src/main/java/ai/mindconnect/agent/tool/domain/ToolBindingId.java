package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * Identifies one tool binding of an agent.
 *
 * <p>A binding belongs to exactly one agent and is never looked up outside
 * it, so the value only has to be unique within that agent. An agent's
 * definition stores it in the binding's metadata, under {@link #METADATA_KEY}. The agent an id
 * belongs to is known from the {@code AgentDefinition} that lists it, and, at
 * call time, from the {@link ToolCallScope}. See {@link EntityId}.
 */
public record ToolBindingId(String value) implements EntityId {

    /** The key in a {@link ToolBinding}'s metadata under which an agent's definition stores the id. */
    public static final String METADATA_KEY = "toolBindingId";

    /** The key of {@link #METADATA_KEY} before 0.9: still read, as queued turns and hand-written agent files carry it. */
    private static final String EARLIER_METADATA_KEY = "agentToolId";

    public ToolBindingId {
        EntityId.check(value);
    }

    public static ToolBindingId of(String value) {
        return new ToolBindingId(value);
    }

    /**
     * The id {@code binding} carries; a fresh one on every call when it carries none, as a binding
     * written by hand or by a program may not — so two calls on such a binding never agree.
     */
    public static ToolBindingId ofOrRandom(ToolBinding binding) {
        Object id = binding.metadata().containsKey(METADATA_KEY) ? binding.metadata().get(METADATA_KEY)
                : binding.metadata().get(EARLIER_METADATA_KEY);
        return id instanceof String value ? of(value) : random();
    }

    /**
     * A new tool entry as an agent's definition stores one that can be edited later: the tool
     * {@code name} with a fresh id and nothing configured.
     */
    public static ToolBinding entry(String name) {
        return entry(ToolBinding.of(name));
    }

    /**
     * {@code binding} as an entry an agent's definition stores: what it carries stays, a missing id
     * becomes a fresh one and missing configuration an empty one, so stored agents keep one shape
     * whoever added the tool.
     */
    public static ToolBinding entry(ToolBinding binding) {
        return binding.withMetadata(METADATA_KEY, ofOrRandom(binding).value()).withOverrides(binding.overrides());
    }

    /** A fresh, unique id. */
    public static ToolBindingId random() {
        return new ToolBindingId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
