package ai.mindconnect.namespace.access.check;

import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.run.WorkflowRunner;

/** The part of {@link AccessCheck} for the stored workflows, their runs and the runner that starts them. */
final class WorkflowAccessCheck {

    private WorkflowAccessCheck() {
    }

    static void install(PluginRegistry registry, Supplier<AccessGuard> guard, Supplier<AccessGrantFollower> follower) {
        registry.decorate(WorkflowDataRepository.class, workflows -> new AccessCheckedWorkflowRepository(workflows,
                guard.get(), follower.get()));
        registry.decorate(WorkflowInstanceRepository.class, runs -> new AccessCheckedWorkflowInstanceRepository(runs,
                guard.get(), registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
        registry.decorate(WorkflowRunner.class, runner -> new AccessCheckedWorkflowRunner(runner, guard.get(),
                registry.get(WorkflowInstanceRepository.class)));
    }
}
