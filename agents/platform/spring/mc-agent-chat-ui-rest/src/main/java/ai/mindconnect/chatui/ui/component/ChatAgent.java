package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.common.DomainException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What the chat reads and sets of the agent a chat runs on: the definition
 * its next turn uses, and what the capabilities keep in that definition's
 * metadata under their own keys. In one place, so that no component reads a
 * map by a key it spelled itself.
 */
public final class ChatAgent {

    /** The symbol of an agent that names none. */
    public static final String DEFAULT_ICON = "bot";

    private ChatAgent() {
    }

    /**
     * The agent the chat's next turn runs on: the chat's copy, under the id
     * and the looks of the stored agent it was taken from.
     */
    public static ManagedAgent effective(SessionManagement sessionManagement, AgentManagement agentManagement, ManagedSession chat) {
        AgentDefinition agentDefinition = sessionManagement.findAgent(chat.id()).orElseThrow(() -> DomainException.notFound(
                "AgentDefinition", chat.agentId().map(id -> id.value()).orElse(chat.id().value())));
        String id = agentDefinition.metadata().get(AgentDefinition.AGENT_ID) instanceof String stored ? stored
                : chat.agentId().map(named -> named.value()).orElse(null);
        Optional<ManagedAgent> origin = id == null ? Optional.empty()
                : agentManagement.findAgent(AgentId.of(id));
        Optional<Instant> now = Optional.of(Instant.now());
        return new ManagedAgent(id == null ? null : AgentId.of(id), agentDefinition,
                origin.flatMap(ManagedAgent::group), origin.flatMap(ManagedAgent::icon),
                origin.flatMap(ManagedAgent::welcomeMessage), ManagedAgent.Status.ACTIVE, now, now, 1);
    }

    /**
     * The agent with its id in its definition, where the tools read whose
     * agent calls them — for a definition a chat keeps for itself, which no
     * agent management writes.
     */
    public static ManagedAgent identified(ManagedAgent agent) {
        if (agent.id() == null) {
            return agent;
        }
        return agent.withDefinition(agent.definition().toBuilder()
                .metadata(AgentDefinition.AGENT_ID, agent.id().value()).build());
    }

    /** {@code null} for an agent without one. */
    public static AgentId id(ManagedAgent agent) {
        return agent == null ? null : agent.id();
    }

    /** The rubric of an agent that names none. */
    public static final String DEFAULT_GROUP = "general";

    public static String group(ManagedAgent agent) {
        return agent.group().filter(group -> !group.isBlank()).orElse(DEFAULT_GROUP);
    }

    public static String icon(ManagedAgent agent) {
        return agent.icon().filter(icon -> !icon.isBlank()).orElse(DEFAULT_ICON);
    }

    /** The name of the LLM configuration the agent runs on; {@code null} for the installation's default. */
    public static String model(ManagedAgent agent) {
        return agent.definition().modelSettings().model();
    }

    public static List<String> subAgents(ManagedAgent agent) {
        return agent.definition().subAgents();
    }

    /** Keeps the rest of the model settings: a temperature is not the model's. */
    public static AgentDefinition withPromptAndModel(AgentDefinition definition, String prompt, String model) {
        return definition.toBuilder().instructions(prompt).model(model).build();
    }

    public static AgentDefinition withTools(AgentDefinition definition, List<ToolBinding> tools) {
        return definition.toBuilder().toolBindings(tools).build();
    }
}
