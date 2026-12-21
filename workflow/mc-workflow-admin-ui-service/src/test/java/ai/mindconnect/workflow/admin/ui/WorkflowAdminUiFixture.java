package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;

/** The workflow screens mounted on a router over in-memory stores, called the way a host's adapter calls them. */
final class WorkflowAdminUiFixture implements AutoCloseable {

    final WorkflowAdminService service;
    final WorkflowAdminUi workflowAdminUi;
    final UiRouter router = new UiRouter();
    private final ObjectMapper json = new ObjectMapper();

    WorkflowAdminUiFixture(Path directory, WorkflowAccessDialog accessDialog) {
        this(directory, accessDialog, RunCheck.NONE);
    }

    WorkflowAdminUiFixture(Path directory, WorkflowAccessDialog accessDialog, RunCheck runCheck) {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(directory, () -> "local", mappers);
        service = new WorkflowAdminService(stores.workflowDataRepository(), stores.workflowInstanceRepository(), null,
                runCheck, mappers);
        workflowAdminUi = new WorkflowAdminUi(WorkflowAdminUiInput.of(service, mappers)
                .withBrowseDirectory(directory).withAccessDialog(accessDialog));
        workflowAdminUi.mountOn(router);
    }

    void save(String id) {
        WorkflowData workflow = new WorkflowData();
        workflow.setName(id);
        service.save(id, workflow);
    }

    UiResponse get(String path) throws Exception {
        return router.dispatch(request("GET", path).build());
    }

    UiResponse post(String path, String jsonBody) throws Exception {
        return router.dispatch(request("POST", path).json(jsonBody).build());
    }

    String getAsJson(String path) throws Exception {
        return asJson(get(path));
    }

    String postAsJson(String path, String jsonBody) throws Exception {
        return asJson(post(path, jsonBody));
    }

    String asJson(UiResponse response) throws Exception {
        return switch (response) {
            case UiResponse.Page page -> json.writeValueAsString(page.page());
            case UiResponse.Patch patch -> json.writeValueAsString(patch.patch());
            default -> throw new AssertionError("Neither a page nor a patch: " + response);
        };
    }

    private UiRequest.Builder request(String method, String path) {
        return router.find(method, path).orElseThrow(() -> new AssertionError("No route for " + method + " " + path));
    }

    @Override
    public void close() {
        workflowAdminUi.close();
    }
}
