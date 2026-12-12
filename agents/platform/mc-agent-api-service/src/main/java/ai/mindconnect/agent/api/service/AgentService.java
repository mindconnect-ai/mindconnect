package ai.mindconnect.agent.api.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agents as the REST API and the admin screens show and change them, in the runtime's own shape
 * ({@link ManagedAgent}), and the rules every agent keeps whoever changes it. Works in the namespace of whoever
 * calls, through the registry's {@link AgentManagement}, which asks the access policy. A missing agent is
 * {@link DomainException} NOT_FOUND, a name another agent has NAME_TAKEN, an agent no session could run with
 * INVALID; a version that is no longer the stored one is a {@link ai.mindconnect.common.StaleVersionException}.
 *
 * <p>What the store owns is not the caller's: the id, the times, the version, and the agent's id in its
 * definition's metadata ({@link AgentDefinition#AGENT_ID}), which an agent is shown without and which the
 * management writes again on every save.
 */
public final class AgentService {

    private final PluginRegistry registry;

    public AgentService(PluginRegistry registry) {
        this.registry = registry;
    }

    /** Every agent the caller may read, by name. */
    public List<ManagedAgent> getAgents() {
        return agents().getAgents().stream().map(AgentService::shown).toList();
    }

    public ManagedAgent getAgent(AgentId id) {
        return shown(stored(id));
    }

    /**
     * The LLM config a new agent runs on when it names none: the runtime's default model, the one the admin
     * UI's form of a new agent shows too; empty where the installation has none.
     */
    public Optional<String> defaultModel() {
        return registry.find(DefaultModel.class).map(DefaultModel::configName);
    }

    /** A new agent; whatever it says of its id, times and version is the store's to set. Active unless it says otherwise. */
    public ManagedAgent create(ManagedAgent agent) {
        ManagedAgent given = checked(agent.status() == null ? agent.withStatus(ManagedAgent.Status.ACTIVE) : agent);
        ManagedAgent fresh = new ManagedAgent(null, given.definition(), given.group(), given.icon(),
                given.welcomeMessage(), given.status(), Optional.empty(), Optional.empty(), 0);
        return shown(agents().create(withTools(fresh, tools(fresh), List.of())));
    }

    /**
     * The agent as {@code change} makes it of the stored one.
     *
     * @param expectedVersion the agent's version as read: a change over a later one is refused; {@code null}
     *                        changes the agent as stored
     */
    public ManagedAgent update(AgentId id, Long expectedVersion, UnaryOperator<ManagedAgent> change) {
        stored(id);
        UnaryOperator<ManagedAgent> checkedChange = stored -> {
            ManagedAgent changed;
            try {
                changed = change.apply(stored);
            } catch (IllegalArgumentException e) {
                throw DomainException.invalid(e.getMessage());
            }
            checked(changed);
            List<ToolBinding> before = tools(stored);
            List<ToolBinding> after = tools(changed);
            return after.equals(before) ? changed : withTools(changed, after, before);
        };
        return shown(expectedVersion == null ? agents().update(id, checkedChange)
                : agents().update(id, expectedVersion, checkedChange));
    }

    /**
     * The agent with its tools as {@code change} makes them of the tools it has, each with its id; the same
     * rules as for the tools of any change.
     *
     * @param version the agent's version as read; {@code null} changes the agent as stored
     */
    public ManagedAgent changeTools(AgentId id, Long version, UnaryOperator<List<ToolBinding>> change) {
        return update(id, version, stored -> stored.withDefinition(
                stored.definition().withToolBindings(change.apply(tools(stored)))));
    }

    /** A new agent like this one, under a name that is free. */
    public ManagedAgent copy(AgentId id) {
        return shown(agents().copy(id));
    }

    public void delete(AgentId id) {
        agents().delete(stored(id).id());
    }

    private ManagedAgent stored(AgentId id) {
        return agents().findAgentById(id).orElseThrow(() -> DomainException.notFound("Agent", id.value()));
    }

    /** The agent as a caller sees it: without the id its definition carries for the tools. */
    private static ManagedAgent shown(ManagedAgent agent) {
        return agent.definition().metadata().containsKey(AgentDefinition.AGENT_ID)
                ? agent.withDefinition(agent.definition().withMetadata(AgentDefinition.AGENT_ID, null)) : agent;
    }

    /** {@code agent} if a session could run it and its capabilities read their settings. */
    private static ManagedAgent checked(ManagedAgent agent) {
        if (agent.definition() == null) throw DomainException.invalid("An agent needs a definition");
        if (agent.status() == null) throw DomainException.invalid("An agent needs a status: ACTIVE, DRAFT or DEPRECATED");
        AgentDefinition definition = agent.definition();
        if (definition.maxRounds() < 1) throw DomainException.invalid("An agent needs at least one round (maxRounds)");
        Object page = definition.metadata().get(ToolResultPlugin.MAX_RESULT_CHARS);
        if (page != null && !(page instanceof Number chars && chars.intValue() > 0)) {
            throw DomainException.invalid(ToolResultPlugin.MAX_RESULT_CHARS + " is a positive number of characters");
        }
        Object memory = definition.metadata().get(MemoryPlugin.MEMORY);
        if (memory != null) {
            try {
                if (!(memory instanceof Map<?, ?> setting)) throw new IllegalArgumentException("not an object");
                @SuppressWarnings("unchecked") Map<String, Object> typed = (Map<String, Object>) setting;
                MemoryPlugin.check(typed);
            } catch (IllegalArgumentException e) {
                throw DomainException.invalid("Invalid memory config: " + e.getMessage());
            }
        }
        return agent;
    }

    /** The agent's tools, each with its id. */
    private static List<ToolBinding> tools(ManagedAgent agent) {
        return agent.definition().tools().stream().map(ToolBindingId::entry).toList();
    }

    /**
     * {@code agent} with these tools, each with an id, without a bare binding of a tool the session's plugins
     * offer by themselves: the name alone adds nothing, while a binding that shapes such a tool stays. A tool
     * that is not one of {@code stored} as it was may not point a path outside the namespace's directory, nor
     * take the name of another tool; what is stored so already is left alone.
     */
    private ManagedAgent withTools(ManagedAgent agent, List<ToolBinding> tools, List<ToolBinding> stored) {
        Set<String> derived = PluginTool.offeredNames(registry);
        Optional<ToolPathConfinement> confinement = registry.find(ToolPathConfinement.class);
        Set<String> names = new HashSet<>();
        List<ToolBinding> kept = new ArrayList<>();
        for (ToolBinding given : tools) {
            ToolBinding tool = ToolBindingId.entry(given);
            if (derived.contains(tool.name()) && !shaped(tool)) continue;
            boolean changed = !stored.contains(tool);
            if (changed) confinement.ifPresent(area -> requireInside(area, tool));
            if (!names.add(tool.name()) && changed && !tool.name().isBlank()) {
                throw DomainException.invalid("Two tools are named '" + tool.name() + "': give one another name");
            }
            kept.add(tool);
        }
        return agent.withDefinition(agent.definition().withToolBindings(kept));
    }

    /** A tool written by whoever edits the agent would otherwise work anywhere on the host, {@code "/"} included. */
    private static void requireInside(ToolPathConfinement confinement, ToolBinding tool) {
        List<String> outside = confinement.outside(tool);
        if (!outside.isEmpty()) {
            throw DomainException.invalid("The override " + String.join(", ", outside)
                    + " must name a directory inside this namespace's own, " + confinement.area() + ".");
        }
    }

    private static boolean shaped(ToolBinding tool) {
        return tool.description().filter(description -> !description.isBlank()).isPresent()
                || !tool.overrides().isEmpty() || tool.needsApproval() || tool.deferred()
                || tool.maxResultChars().isPresent();
    }

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }
}
