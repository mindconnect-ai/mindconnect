package ai.mindconnect.agent.admin.namespaces;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stores a namespace's admins own, each wrapped in the one question that
 * decides it ({@link NamespaceWriteGuard}): for agents and skills the
 * installation's access policy ({@code MANAGE}), for the rest the role. Reading is untouched — a user of a
 * namespace chats with its agents, which means loading them — so only the
 * writing methods ask.
 *
 * <p>They are decorators rather than a check inside each store, because a
 * store is written once per persistence backend and the question belongs to
 * the installation, not to files or to Postgres.
 */
public final class GuardedRepositories {

    private GuardedRepositories() {
    }

    /**
     * The agents as the agent pages reach them, through the runtime: the
     * same question at the same writes, or going that way would go round it.
     */
    public record ManagedAgents(AgentManagement delegate, NamespaceWriteGuard guard) implements AgentManagement {

        @Override
        public ManagedAgent create(ManagedAgent agent) {
            guard.require(AccessAction.MANAGE, () -> AccessResource.Agent.of(agent.definition().name()), "an agent");
            return delegate.create(agent);
        }

        @Override
        public ManagedAgent update(AgentId id, long expectedVersion,
                                   UnaryOperator<ManagedAgent> change) {
            manage(id);
            return delegate.update(id, expectedVersion, change);
        }

        @Override
        public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
            manage(id);
            return delegate.update(id, change);
        }

        @Override
        public ManagedAgent copy(AgentId id) {
            manage(id);
            return delegate.copy(id);
        }

        @Override
        public void delete(AgentId id) {
            manage(id);
            delegate.delete(id);
        }

        @Override
        public List<ManagedAgent> getAgents() {
            return delegate.getAgents();
        }

        @Override
        public Optional<ManagedAgent> findAgentById(AgentId id) {
            return delegate.findAgentById(id);
        }

        @Override
        public Optional<ManagedAgent> findAgentByName(String name) {
            return delegate.findAgentByName(name);
        }

        /** One that does not exist is asked about by the role alone. */
        private void manage(AgentId id) {
            delegate.findAgentById(id).ifPresentOrElse(agent -> guard.require(AccessAction.MANAGE,
                    () -> AccessResource.Agent.of(agent.definition().name()), "an agent"),
                    () -> guard.requireAdmin("an agent"));
        }
    }

    /** LLM configurations: the models and the keys behind them. */
    public record LlmConfigs(LlmConfigRepository delegate, NamespaceWriteGuard guard)
            implements LlmConfigRepository {

        @Override
        public void save(LlmConfig config) {
            guard.requireAdmin("an LLM config");
            delegate.save(config);
        }

        @Override
        public void deleteById(LlmConfigId id) {
            guard.requireAdmin("an LLM config");
            delegate.deleteById(id);
        }

        @Override
        public Optional<LlmConfig> findById(LlmConfigId id) {
            return delegate.findById(id);
        }

        @Override
        public Optional<LlmConfig> findByName(String name) {
            return delegate.findByName(name);
        }

        @Override
        public List<LlmConfig> findAll() {
            return delegate.findAll();
        }
    }

    /** LLM prices: what the configs cost, which the admins who own the configs maintain. */
    public record LlmPrices(LlmPriceRepository delegate, NamespaceWriteGuard guard)
            implements LlmPriceRepository {

        @Override
        public void save(LlmPrice price) {
            guard.requireAdmin("an LLM price");
            delegate.save(price);
        }

        @Override
        public void deleteById(LlmPriceId id) {
            guard.requireAdmin("an LLM price");
            delegate.deleteById(id);
        }

        @Override
        public Optional<LlmPrice> findById(LlmPriceId id) {
            return delegate.findById(id);
        }

        @Override
        public List<LlmPrice> findByConfigName(String configName) {
            return delegate.findByConfigName(configName);
        }

        @Override
        public List<LlmPrice> findAll() {
            return delegate.findAll();
        }
    }

    /** LLM configurations as the screens reach them, through their service: the same question at the same writes. */
    public record ConfigService(LlmConfigService delegate, NamespaceWriteGuard guard) implements LlmConfigService {

        @Override
        public List<LlmConfig> getConfigs() {
            return delegate.getConfigs();
        }

        @Override
        public Optional<LlmConfig> findConfig(LlmConfigId id) {
            return delegate.findConfig(id);
        }

        @Override
        public Optional<LlmConfig> findConfig(String name) {
            return delegate.findConfig(name);
        }

        @Override
        public Optional<LlmConfig> findResolvedConfig(String name) {
            return delegate.findResolvedConfig(name);
        }

        @Override
        public LlmConfig save(LlmConfig config) {
            guard.requireAdmin("an LLM config");
            return delegate.save(config);
        }

        @Override
        public boolean delete(LlmConfigId id) {
            guard.requireAdmin("an LLM config");
            return delegate.delete(id);
        }
    }

    /** LLM prices as the screens reach them, through their service. */
    public record PriceService(LlmPriceService delegate, NamespaceWriteGuard guard) implements LlmPriceService {

        @Override
        public List<LlmPrice> getPrices() {
            return delegate.getPrices();
        }

        @Override
        public List<LlmPrice> getPrices(String configName) {
            return delegate.getPrices(configName);
        }

        @Override
        public Optional<LlmPrice> findPrice(LlmPriceId id) {
            return delegate.findPrice(id);
        }

        @Override
        public LlmPrice save(LlmPrice price) {
            guard.requireAdmin("an LLM price");
            return delegate.save(price);
        }

        @Override
        public void delete(LlmPriceId id) {
            guard.requireAdmin("an LLM price");
            delegate.delete(id);
        }
    }

    /** Skills: what the agents of this namespace know how to do. */
    public record Skills(SkillRepository delegate, NamespaceWriteGuard guard) implements SkillRepository {

        @Override
        public Skill save(Skill skill) {
            guard.require(AccessAction.MANAGE, () -> AccessResource.Skill.of(skill.name()), "a skill");
            return delegate.save(skill);
        }

        @Override
        public void deleteById(SkillId id) {
            delegate.findById(id).ifPresentOrElse(
                    skill -> guard.require(AccessAction.MANAGE, () -> AccessResource.Skill.of(skill.name()), "a skill"),
                    () -> guard.requireAdmin("a skill"));
            delegate.deleteById(id);
        }

        @Override
        public Optional<Skill> findById(SkillId id) {
            return delegate.findById(id);
        }

        @Override
        public Optional<Skill> findByName(String name) {
            return delegate.findByName(name);
        }

        @Override
        public List<Skill> findAll() {
            return delegate.findAll();
        }
    }

    /** Workflow definitions: the editor's side. Running one writes instances, which are not these. */
    public record Workflows(WorkflowDataRepository delegate, NamespaceWriteGuard guard)
            implements WorkflowDataRepository {

        @Override
        public void save(String id, WorkflowData workflow) {
            guard.requireAdmin("a workflow");
            delegate.save(id, workflow);
        }

        @Override
        public boolean delete(String id) {
            guard.requireAdmin("a workflow");
            return delegate.delete(id);
        }

        @Override
        public List<String> listIds() {
            return delegate.listIds();
        }

        @Override
        public Optional<WorkflowData> findById(String id) {
            return delegate.findById(id);
        }
    }

    /**
     * MCP servers: registering one gives every agent of the namespace its tools,
     * and a registration carries the credentials it starts with. Probing a draft
     * and refreshing a registration are writes too — the first reaches out to a
     * server of the caller's choosing, the second replaces what is stored.
     */
    public record McpServers(McpRegistryAdmin delegate, NamespaceWriteGuard guard) implements McpRegistryAdmin {

        @Override
        public void save(McpServerRegistration registration) {
            guard.requireAdmin("an MCP server");
            delegate.save(registration);
        }

        @Override
        public void delete(McpServerId id) {
            guard.requireAdmin("an MCP server");
            delegate.delete(id);
        }

        @Override
        public McpProbeResult probe(McpServerRegistration draft) {
            guard.requireAdmin("an MCP server");
            return delegate.probe(draft);
        }

        @Override
        public void refresh(McpServerId id) {
            guard.requireAdmin("an MCP server");
            delegate.refresh(id);
        }

        @Override
        public List<McpServerRegistration> all() {
            return delegate.all();
        }

        @Override
        public Optional<McpServerRegistration> findById(McpServerId id) {
            return delegate.findById(id);
        }

        @Override
        public McpDiscovery discovery(McpServerId id) {
            return delegate.discovery(id);
        }
    }
}
