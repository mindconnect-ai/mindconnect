package ai.mindconnect.workflow.persistence;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/** The workflows and their instances as a plugin of the kernel; a subclass says where they are kept. */
public abstract class WorkflowRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "workflow-repository";
    }

    /** Made once, when a repository is first asked for: what it needs is in the registry by then. */
    protected abstract WorkflowRepositoryFactory factory(PluginRegistry registry);

    @Override
    public final void install(PluginRegistry registry) {
        registry.provide(WorkflowRepositoryFactory.class, () -> factory(registry));
        registry.provide(WorkflowDataRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowDataRepository());
        registry.provide(WorkflowInstanceRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowInstanceRepository());
    }
}
