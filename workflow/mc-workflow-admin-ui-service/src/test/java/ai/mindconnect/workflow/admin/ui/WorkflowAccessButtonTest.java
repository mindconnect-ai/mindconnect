package ai.mindconnect.workflow.admin.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The list and a workflow's page offer the access dialog where the host serves one, opened for the workflow's
 * id, and offer nothing where there is none.
 */
class WorkflowAccessButtonTest {

    @TempDir
    Path instances;

    private WorkflowAdminUiFixture screens(WorkflowAccessDialog dialog) {
        WorkflowAdminUiFixture screens = new WorkflowAdminUiFixture(instances, dialog);
        screens.save("payroll");
        return screens;
    }

    @Test
    void with_the_dialog_served_the_list_and_the_page_open_it_for_the_workflow() throws Exception {
        try (WorkflowAdminUiFixture screens = screens(new WorkflowAccessDialog("/admin/access/workflows"))) {
            assertThat(screens.getAsJson("/workflow-admin"))
                    .contains("\"id\":\"access\"", "/admin/access/workflows/{id}");
            assertThat(screens.getAsJson("/workflow-admin/payroll"))
                    .contains("\"id\":\"access\"", "/admin/access/workflows/payroll");
        }
    }

    @Test
    void without_the_dialog_there_is_no_access_button() throws Exception {
        try (WorkflowAdminUiFixture screens = screens(null)) {
            assertThat(screens.getAsJson("/workflow-admin")).doesNotContain("\"id\":\"access\"");
            assertThat(screens.getAsJson("/workflow-admin/payroll")).doesNotContain("\"id\":\"access\"");
        }
    }
}
