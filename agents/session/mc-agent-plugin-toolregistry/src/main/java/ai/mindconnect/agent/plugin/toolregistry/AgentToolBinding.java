package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;

/**
 * A tool entry as an agent's definition stores one that a person or a page
 * can edit later: besides the tool's name it carries an id of its own, by
 * which an agent's tool page addresses it, and what the agent configures for
 * the tool, empty to begin with. Every entry an agent's tool page, an
 * imported agent file or a chat's tool picker adds has this shape, so stored
 * agents keep one shape whoever added the tool.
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
