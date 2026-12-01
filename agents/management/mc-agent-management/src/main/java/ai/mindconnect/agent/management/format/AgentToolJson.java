package ai.mindconnect.agent.management.format;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A tool entry of an agent, flat, as a client sends it to replace an agent's
 * tools, lenient where a hand-written list is: a missing id gets a fresh one,
 * missing flags take their defaults. Older lists carry {@code toolType},
 * {@code toolConfig}, {@code inputSchema} or an {@code agentDefinitionId};
 * they are ignored, so those lists keep loading.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentToolJson(String id, String name, String description, Map<String, Object> overrides,
                            Boolean enabled, Boolean deferred, Boolean needsApproval, Integer maxResultChars) {

    public static AgentToolJson of(ToolBinding tool) {
        return new AgentToolJson(ToolBindingId.ofOrRandom(tool).value(), tool.name(), tool.description().orElse(null),
                tool.overrides(), true, tool.deferred(), tool.needsApproval(),
                tool.maxResultChars().isPresent() ? tool.maxResultChars().getAsInt() : null);
    }

    /** The entries as the agent's bindings; an entry sent switched off is a tool the agent does not have. */
    public static List<ToolBinding> bindings(List<AgentToolJson> tools) {
        return tools == null ? List.of()
                : tools.stream().filter(AgentToolJson::switchedOn).map(AgentToolJson::toBinding).toList();
    }

    public static List<AgentToolJson> of(List<ToolBinding> tools) {
        return tools == null ? List.of() : tools.stream().map(AgentToolJson::of).toList();
    }

    /** Whether the entry is switched on: it is unless it says otherwise. */
    public boolean switchedOn() {
        return enabled == null || enabled;
    }

    /** The entry as the binding an agent's definition stores. */
    public ToolBinding toBinding() {
        return new ToolBinding(name, deferred != null && deferred, Map.of())
                .withMetadata(ToolBindingId.METADATA_KEY, id == null ? EntityId.randomValue() : id)
                .withOverrides(overrides == null ? Map.of() : overrides)
                .withDescription(description)
                .withMetadata(ToolBinding.MAX_RESULT_CHARS, maxResultChars)
                .withNeedsApproval(needsApproval != null && needsApproval);
    }
}
