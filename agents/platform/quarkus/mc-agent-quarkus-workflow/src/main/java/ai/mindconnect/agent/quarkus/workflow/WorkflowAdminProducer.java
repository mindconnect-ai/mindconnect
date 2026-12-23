package ai.mindconnect.agent.quarkus.workflow;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.host.workflow.WorkflowAdminHost;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUi;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUiInput;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * Hands the application the workflow admin of its runtime ({@link WorkflowAdminHost}) and its screens under
 * {@code /workflow-admin} as endpoints of the admin UI, which lays its shell around them.
 */
@Singleton
public class WorkflowAdminProducer {

    @Produces
    @Singleton
    WorkflowAdminService workflowAdminService(PluginRegistry registry) {
        return WorkflowAdminHost.adminService(registry);
    }

    @Produces
    @Singleton
    RunThreadContext workflowRunThreadContext(ThreadBoundScopeSupplier scope) {
        return WorkflowAdminHost.runThreadContext(scope);
    }

    @Produces
    @Singleton
    WorkflowAdminUi workflowAdminUi(WorkflowAdminService service, JsonMapperFactory json, SettingSource settingSource,
                                    RunThreadContext runThreadContext) {
        return new WorkflowAdminUi(WorkflowAdminUiInput.of(service, json)
                .withBrowseDirectory(WorkflowAdminHost.browseDirectory(settingSource).orElse(null))
                .withRunThreadContext(runThreadContext)
                .withAccessDialog(new WorkflowAccessDialog(AccessUiService.API + "/workflows")));
    }

    void close(@Disposes WorkflowAdminUi workflowAdminUi) {
        workflowAdminUi.close();
    }

    @Produces
    @Singleton
    AdminEndpointContribution workflowScreens(WorkflowAdminUi workflowAdminUi) {
        return runtime -> workflowAdminUi.endpoints();
    }
}
