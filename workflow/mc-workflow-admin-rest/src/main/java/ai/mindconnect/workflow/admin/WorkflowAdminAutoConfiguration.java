package ai.mindconnect.workflow.admin;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.admin.api.WorkflowApiController;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUi;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUiInput;
import ai.mindconnect.workflow.persistence.file.FileWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.file.FileWorkflowInstanceRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.nio.file.Path;

/**
 * Auto-configures the embeddable workflow admin on a Spring Boot host: the admin service, the REST API and the
 * screens ({@link WorkflowAdminUi}), which the host mounts on its {@code UiRouter} — with
 * {@link WorkflowAdminUi#mountOn} in a {@code UiRouterCustomizer}, or as endpoints of its own admin UI. The default
 * store is a {@link FileWorkflowDataRepository}; a host's own {@link WorkflowDataRepository} bean replaces it. A
 * host with a {@link PluginRegistry} keeps its workflows there and brings its own admin service: no store here.
 */
@Configuration(proxyBeanMethods = false)
// The agents' runtime, whose registry keeps the workflows, is made before.
@AutoConfigureAfter(name = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration")
@ConditionalOnWebApplication
@Import(WorkflowApiController.class)
public class WorkflowAdminAutoConfiguration {

    /** The shared operations layer both the UI and the REST API delegate to. */
    @Bean
    @ConditionalOnMissingBean
    public WorkflowAdminService workflowAdminService(
            WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository, JsonMapperFactory json) {
        return new WorkflowAdminService(store, workflowInstanceRepository, null, RunCheck.NONE, json);
    }

    /**
     * The screens under {@code /workflow-admin}, for the host to mount.
     *
     * @param browseDirectory the base directory the run form's file chooser browses; the user's home when blank
     * @param runThreadContext what a run carries onto its worker thread: the host's, or nothing
     * @param accessDialog where the host opens who may use a workflow; absent where it serves no such dialog
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public WorkflowAdminUi workflowAdminUi(
            WorkflowAdminService service, JsonMapperFactory json,
            @Value("${mindconnect.workflow-admin.browse-dir:${mindconnect.tools.base-dir:}}") String browseDirectory,
            ObjectProvider<RunThreadContext> runThreadContext, ObjectProvider<WorkflowAccessDialog> accessDialog) {
        return new WorkflowAdminUi(WorkflowAdminUiInput.of(service, json)
                .withBrowseDirectory(browseDirectory == null || browseDirectory.isBlank() ? null : Path.of(browseDirectory))
                .withRunThreadContext(runThreadContext.getIfAvailable())
                .withAccessDialog(accessDialog.getIfAvailable()));
    }

    @Bean
    @ConditionalOnMissingBean({WorkflowDataRepository.class, PluginRegistry.class})
    @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
    public WorkflowDataRepository workflowDataRepository(
            @Value("${mindconnect.data.base-dir:data}") String dir,
            @Value("${mindconnect.namespace:local}") String partition,
            JsonMapperFactory json) {
        return new FileWorkflowDataRepository(Path.of(dir), () -> partition, json);
    }

    /** Where runs live, on disk so a run outlives the process that started it. */
    @Bean
    @ConditionalOnMissingBean({WorkflowInstanceRepository.class, PluginRegistry.class})
    @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
    public WorkflowInstanceRepository workflowInstanceRepository(
            @Value("${mindconnect.data.base-dir:data}") String dir,
            @Value("${mindconnect.namespace:local}") String partition,
            JsonMapperFactory json) {
        return new FileWorkflowInstanceRepository(Path.of(dir), () -> partition, json);
    }
}
