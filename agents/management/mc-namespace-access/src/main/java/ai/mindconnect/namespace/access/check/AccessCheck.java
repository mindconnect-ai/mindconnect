package ai.mindconnect.namespace.access.check;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedAgentResolver;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The one list of what the registry hands out checked: each service or store that keeps definitions or
 * sessions, decorated whoever provides it, so that every door — the management API, REST, the UIs, an
 * installer, the runtime — asks the same questions. The core registers them as they are; without the access
 * plugin nothing here runs and nothing is checked.
 */
public final class AccessCheck {

    private AccessCheck() {
    }

    public static void install(PluginRegistry registry) {
        Supplier<Optional<AccessGuard>> guard = () -> registry.find(AccessGuard.class);
        registry.decorate(AgentManagement.class, agents -> new AccessCheckedAgentManagement(agents, guard));
        registry.decorate(SessionManagement.class, sessions -> new AccessCheckedSessionManagement(sessions,
                registry.supplier(AgentRepository.class), guard,
                registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
        // Whoever the turn runs for, the session's user is asked.
        registry.decorate(ManagedAgentResolver.class, agents -> session -> new AccessCheckedAgentResolver(
                agents.forSession(session), session.userId(), guard));
        registry.decorate(SkillRepository.class, skills -> new AccessCheckedSkillRepository(skills, guard));
        // The user of a chat's upload store is known from the chat's session.
        registry.decorate(VectorStoreService.class, stores -> new AccessCheckedVectorStoreService(stores, guard,
                chat -> registry.find(SessionRepository.class).flatMap(sessions -> sessions.findById(chat))
                        .map(Session::userId)));
        registry.decorate(LlmConfigRepository.class, configs -> new AccessCheckedLlmConfigRepository(configs, guard));
        registry.decorate(LlmPriceRepository.class, prices -> new AccessCheckedLlmPriceRepository(prices, guard));
        registry.decorate(WorkflowDataRepository.class, workflows -> new AccessCheckedWorkflowRepository(workflows, guard));
    }
}
