package ai.mindconnect.agent.management.agent;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agent editing on the registry's {@link AgentManagement}, asked per call: where the access plugin decorates
 * it, every read and write here is checked as the caller's.
 */
public final class DefaultAgentEditingService implements AgentEditingService {

    private final PluginRegistry registry;
    private final AgentToolBindingService toolBindingService;

    public DefaultAgentEditingService(PluginRegistry registry) {
        this.registry = registry;
        this.toolBindingService = new AgentToolBindingService(registry);
    }

    @Override
    public List<ManagedAgent> getAgents() {
        return agents().getAgents().stream().map(DefaultAgentEditingService::withoutStoreMetadata).toList();
    }

    @Override
    public ManagedAgent getAgent(AgentId id) {
        return withoutStoreMetadata(stored(id));
    }

    @Override
    public Optional<String> findDefaultModel() {
        return registry.find(DefaultModel.class).map(DefaultModel::configName);
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        ManagedAgent given = validated(agent.status() == null ? agent.withStatus(ManagedAgent.Status.ACTIVE) : agent);
        ManagedAgent fresh = new ManagedAgent(null, given.definition(), given.group(), given.icon(),
                given.welcomeMessage(), given.status(), Optional.empty(), Optional.empty(), 0);
        return withoutStoreMetadata(agents().create(toolBindingService.withTools(fresh, tools(fresh), List.of())));
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return withoutStoreMetadata(agents().update(id, expectedVersion, validated(change)));
    }

    @Override
    public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return withoutStoreMetadata(agents().update(id, validated(change)));
    }

    @Override
    public ManagedAgent updateTools(AgentId id, UnaryOperator<List<ToolBinding>> change) {
        return update(id, stored -> stored.withDefinition(
                stored.definition().withToolBindings(change.apply(tools(stored)))));
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        return withoutStoreMetadata(agents().copy(id));
    }

    @Override
    public void delete(AgentId id) {
        agents().delete(stored(id).id());
    }

    /** {@code change} with the rules of an edited agent applied to what it makes of the stored one. */
    private UnaryOperator<ManagedAgent> validated(UnaryOperator<ManagedAgent> change) {
        return stored -> {
            ManagedAgent changed;
            try {
                changed = change.apply(stored);
            } catch (IllegalArgumentException e) {
                throw DomainException.invalid(e.getMessage());
            }
            validated(changed);
            List<ToolBinding> before = tools(stored);
            List<ToolBinding> after = tools(changed);
            return after.equals(before) ? changed : toolBindingService.withTools(changed, after, before);
        };
    }

    private ManagedAgent stored(AgentId id) {
        return agents().findAgentById(id).orElseThrow(() -> NotFoundException.of("Agent", id.value()));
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

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }
}
