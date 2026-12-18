package ai.mindconnect.workflow.admin.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;

/**
 * The list and a workflow's page offer the access dialog where the host serves one, opened for the workflow's
 * id, and offer nothing where there is none.
 */
class WorkflowAccessButtonTest {

    @TempDir
    Path instances;

    private final ObjectMapper json = new ObjectMapper();

    private WorkflowAdminUiController controller(WorkflowAccessDialog dialog) {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(instances, () -> "local",
                mappers);
        WorkflowAdminService service = new WorkflowAdminService(stores.workflowDataRepository(),
                stores.workflowInstanceRepository(), null, RunCheck.NONE, mappers);
        WorkflowData payroll = new WorkflowData();
        payroll.setName("payroll");
        service.save("payroll", payroll);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (dialog != null) {
            beans.addBean("workflowAccessDialog", dialog);
        }
        return new WorkflowAdminUiController(service, json, mappers, instances.toString(),
                beans.getBeanProvider(RunThreadContext.class), beans.getBeanProvider(WorkflowAccessDialog.class));
    }

    @Test
    void with_the_dialog_served_the_list_and_the_page_open_it_for_the_workflow() throws Exception {
        WorkflowAdminUiController controller = controller(new WorkflowAccessDialog("/admin/access/workflows"));

        assertThat(json.writeValueAsString(controller.list(null)))
                .contains("\"id\":\"access\"", "/admin/access/workflows/{id}");
        assertThat(json.writeValueAsString(controller.view("payroll")))
                .contains("\"id\":\"access\"", "/admin/access/workflows/payroll");
    }

    @Test
    void without_the_dialog_there_is_no_access_button() throws Exception {
        WorkflowAdminUiController controller = controller(null);

        assertThat(json.writeValueAsString(controller.list(null))).doesNotContain("\"id\":\"access\"");
        assertThat(json.writeValueAsString(controller.view("payroll"))).doesNotContain("\"id\":\"access\"");
    }
}
