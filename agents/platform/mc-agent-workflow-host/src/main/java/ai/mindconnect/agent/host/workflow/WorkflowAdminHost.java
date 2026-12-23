package ai.mindconnect.agent.host.workflow;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The workflow admin of a host of the agent runtime, whatever framework wires it. Workflows live in a namespace
 * like everything else of the agents area: the stores are the runtime's, read as the caller may read them, a
 * stored workflow runs where the caller may use it, and a run's thread is bound to the scope of the request that
 * started it.
 */
public final class WorkflowAdminHost {

    private WorkflowAdminHost() {
    }

    /**
     * The admin's runs are the runtime's runner's, which resolves {@code ${env.X}} through the host's
     * {@code EnvVarResolver} — on a server the user's, the namespace's and the process's variables — like the LLM
     * gateways do; and start a stored workflow where the caller may use it ({@link AccessRunCheck}).
     */
    public static WorkflowAdminService adminService(PluginRegistry registry) {
        return new WorkflowAdminService(
                ReadCheckedWorkflowRepository.of(registry), registry.get(WorkflowInstanceRepository.class),
                registry.get(WorkflowRunner.class), new AccessRunCheck(
                        () -> registry.find(AccessGuard.class),
                        () -> registry.find(ScopeSupplier.class).flatMap(scope -> scope.get().userIfAny())));
    }

    /**
     * The base directory the run form's file chooser browses: {@code workflow-admin.browse-dir}, else the tools'
     * {@code tools.base-dir}; where neither is set the screens take the user's home.
     */
    public static Optional<Path> browseDirectory(SettingSource settingSource) {
        return settingSource.get("workflow-admin.browse-dir").filter(directory -> !directory.isBlank())
                .or(() -> settingSource.get("tools.base-dir").filter(directory -> !directory.isBlank()))
                .map(Path::of);
    }

    /**
     * A run works in the namespace of the request that started it, its thread bound to the request's scope, so
     * its tool and agent steps act for the request's user (their mail, their connections), not for the workflow
     * user, who has none.
     */
    public static RunThreadContext runThreadContext(ThreadBoundScopeSupplier scope) {
        return body -> scope.isBound() ? scope.wrap(body) : body;
    }
}
