package ai.mindconnect.agent.api.service.agent;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.common.DomainException;

/**
 * Creating, changing and showing agents the way this installation does it, for the REST API
 * ({@link AgentApiService}) and the admin screens alike, in the runtime's own shape
 * ({@link ManagedAgent}), and the rules every agent keeps whoever changes it. Works in the scope of the calling
 * thread, through the runtime's {@link AgentManagement}, which asks the access policy. A missing agent is
 * {@link DomainException} NOT_FOUND, a name another agent has NAME_TAKEN, an agent no session could run with
 * INVALID; a version that is no longer the stored one is a {@link ai.mindconnect.common.StaleVersionException}.
 *
 * <p>What the store owns is not the caller's: the id, the times, the version, and the agent's id in its
 * definition's metadata ({@link AgentDefinition#AGENT_ID}), which an agent is shown without and which the
 * management writes again on every save.
 */
public final class AgentEditingService {

    private final ManagementRuntime runtime;
    private final AgentToolBindingService toolBindings;

    /**
     * @param pluginToolNames the names of the tools the session's plugins offer by themselves
     *                        ({@code PluginTool.offeredNames}): an agent needs no bare binding of one
     */
    public AgentEditingService(ManagementRuntime runtime, Supplier<Set<String>> pluginToolNames) {
        this.runtime = runtime;
        this.toolBindings = new AgentToolBindingService(runtime, pluginToolNames);
    }

    /** Every agent the caller may read, by name. */
    public List<ManagedAgent> getAgents() {
        return agents().getAgents().stream().map(AgentEditingService::withoutStoreMetadata).toList();
    }

    public ManagedAgent getAgent(AgentId id) {
        return withoutStoreMetadata(stored(id));
    }

    /**
     * The LLM config a new agent runs on when it names none: the runtime's default model, the one the admin
     * UI's form of a new agent shows too; empty where the installation has none.
     */
    public Optional<String> defaultModel() {
        return defaultModelOfRuntime().map(DefaultModel::configName);
    }

    /** A new agent; whatever it says of its id, times and version is the store's to set. Active unless it says otherwise. */
    public ManagedAgent create(ManagedAgent agent) {
        ManagedAgent given = validated(agent.status() == null ? agent.withStatus(ManagedAgent.Status.ACTIVE) : agent);
        ManagedAgent fresh = new ManagedAgent(null, given.definition(), given.group(), given.icon(),
                given.welcomeMessage(), given.status(), Optional.empty(), Optional.empty(), 0);
        return withoutStoreMetadata(agents().create(toolBindings.withTools(fresh, tools(fresh), List.of())));
    }

    /**
     * The agent as {@code change} makes it of the stored one.
     *
     * @param expectedVersion the agent's version as read: a change over a later one is refused; empty changes the
     *                        agent as stored
     */
    public ManagedAgent update(AgentId id, Optional<Long> expectedVersion, UnaryOperator<ManagedAgent> change) {
        UnaryOperator<ManagedAgent> validatedChange = stored -> {
            ManagedAgent changed;
            try {
                changed = change.apply(stored);
            } catch (IllegalArgumentException e) {
                throw DomainException.invalid(e.getMessage());
            }
            validated(changed);
            List<ToolBinding> before = tools(stored);
            List<ToolBinding> after = tools(changed);
            return after.equals(before) ? changed : toolBindings.withTools(changed, after, before);
        };
        return withoutStoreMetadata(expectedVersion.map(version -> agents().update(id, version, validatedChange))
                .orElseGet(() -> agents().update(id, validatedChange)));
    }

    /**
     * The agent as stored with its tools as {@code change} makes them of the tools it has, each with its id; the same
     * rules as for the tools of any change.
     */
    public ManagedAgent changeTools(AgentId id, UnaryOperator<List<ToolBinding>> change) {
        return update(id, Optional.empty(), stored -> stored.withDefinition(
                stored.definition().withToolBindings(change.apply(tools(stored)))));
    }

    /** A new agent like this one, under a name that is free. */
    public ManagedAgent copy(AgentId id) {
        return withoutStoreMetadata(agents().copy(id));
    }

    public void delete(AgentId id) {
        agents().delete(stored(id).id());
    }

    private ManagedAgent stored(AgentId id) {
        return agents().findAgentById(id).orElseThrow(() -> DomainException.notFound("Agent", id.value()));
    }

    /** The agent as a caller sees it: without the id its definition carries for the tools. */
    private static ManagedAgent withoutStoreMetadata(ManagedAgent agent) {
        return agent.definition().metadata().containsKey(AgentDefinition.AGENT_ID)
                ? agent.withDefinition(agent.definition().withMetadata(AgentDefinition.AGENT_ID, null)) : agent;
    }

    /** {@code agent} if a session could run it and its capabilities read their settings. */
    private static ManagedAgent validated(ManagedAgent agent) {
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

    private Optional<DefaultModel> defaultModelOfRuntime() {
        return runtime.find(DefaultModel.class);
    }

    private AgentManagement agents() {
        return runtime.current().agentManagement();
    }
}
