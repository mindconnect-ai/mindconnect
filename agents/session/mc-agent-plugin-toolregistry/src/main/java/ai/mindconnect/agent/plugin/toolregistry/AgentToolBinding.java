package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;

/**
 * A tool entry as an agent's definition stores one that can be edited later: besides the tool's
 * name it carries an id of its own to address it by, and the agent's configuration for the tool.
 * Every added entry takes this shape, so stored agents keep one shape whoever added the tool.
 */
public final class AgentToolBinding {

    private AgentToolBinding() {
    }

    /** A new entry for the tool {@code name}, with a fresh id and nothing configured. */
    public static ToolBinding of(String name) {
        return of(ToolBinding.of(name));
    }

    /**
     * {@code binding} as an entry: what it carries stays, a missing id becomes a fresh one and
     * missing configuration an empty one, as for a binding a program wrote.
     */
    public static ToolBinding of(ToolBinding binding) {
        return binding
                .withMetadata(ToolBindingId.METADATA_KEY, ToolBindingId.ofOrRandom(binding).value())
                .withOverrides(binding.overrides());
    }
}
