package ai.mindconnect.namespace.access.check;

import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedAgentResolver;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The one list of what the registry hands out checked, with {@link SessionAccessCheck} for the sessions: each
 * service or store that keeps definitions or sessions, decorated whoever provides it, so that every door — the
 * management API, REST, the UIs, an installer, the runtime — asks the same questions, of the registry's
 * {@link AccessGuard}. The core registers them as they are; without the access plugin nothing here runs and
 * nothing is checked.
 */
public final class AccessCheck {

    private static final AccessGrantFollower UNFOLLOWED = new AccessGrantFollower() {
        @Override
        public void onRenamed(AccessResource from, AccessResource to) {
        }

        @Override
        public void onDeleted(AccessResource what) {
        }
    };

    private AccessCheck() {
    }

    public static void install(PluginRegistry registry) {
        Supplier<AccessGuard> guard = registry.supplier(AccessGuard.class);
        // Without a follower nothing outlives a rename or a delete, as there are no grants to carry along.
        Supplier<AccessGrantFollower> follower = () -> registry.find(AccessGrantFollower.class).orElse(UNFOLLOWED);
        registry.decorate(AgentManagement.class, agents -> new AccessCheckedAgentManagement(agents, guard.get(),
                follower.get()));
        // The sessions, their turns and what they work with, and the users' own tools.
        SessionAccessCheck.install(registry, guard);
        // Whoever the turn runs for, the session's user is asked.
        registry.decorate(ManagedAgentResolver.class, agents -> session -> new AccessCheckedAgentResolver(
                agents.forSession(session), session.userId(), guard.get()));
        registry.decorate(SkillRepository.class, skills -> new AccessCheckedSkillRepository(skills, guard.get(),
                follower.get()));
        // The user of a chat's upload store is known from the chat's session.
        registry.decorate(VectorStoreService.class, stores -> new AccessCheckedVectorStoreService(stores, guard.get(),
                follower.get(), chat -> registry.find(SessionRepository.class).flatMap(sessions -> sessions.findById(chat))
                        .map(Session::userId),
                () -> registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local).namespace()));
        registry.decorate(LlmConfigRepository.class, configs -> new AccessCheckedLlmConfigRepository(configs, guard.get(),
                follower.get()));
        registry.decorate(LlmConfigTestService.class, tests -> new AccessCheckedLlmConfigTestService(tests,
                guard.get()));
        registry.decorate(LlmPriceRepository.class, prices -> new AccessCheckedLlmPriceRepository(prices, guard.get(),
                follower.get()));
        registry.decorate(WorkflowDataRepository.class, workflows -> new AccessCheckedWorkflowRepository(workflows, guard.get(),
                follower.get()));
        registry.decorate(WorkflowInstanceRepository.class, runs -> new AccessCheckedWorkflowInstanceRepository(runs,
                guard.get(), registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
        registry.decorate(TranscriptionService.class, transcriptionService -> new AccessCheckedTranscriptionService(
                transcriptionService, guard.get(), registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
    }
}
