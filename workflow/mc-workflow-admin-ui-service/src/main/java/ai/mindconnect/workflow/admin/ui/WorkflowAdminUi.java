package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.common.Facade;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.workflow.admin.run.ParamCoercion;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.edit.WorkflowMutator;

import java.util.List;

/**
 * The workflow admin's screens of one host, under {@link WorkflowAdminAddress#BASE}: builds what the screens share
 * once from what the host hands in, and the endpoints by topic (list, editor, parameters, run, run trace, kept runs).
 * A host with an admin UI of its own takes {@link #endpoints()} into it; any other mounts them with
 * {@link #mountOn}. Closing stops the executor of the streamed runs.
 */
@Facade
public final class WorkflowAdminUi implements AutoCloseable {

    private final LiveRunExecution liveRunExecution;
    private final List<Object> endpoints;

    public WorkflowAdminUi(WorkflowAdminUiInput input) {
        WorkflowAdminService service = input.service();
        StepJsonMapper stepJsonMapper = new StepJsonMapper(input.json());
        ParamCoercion paramCoercion = new ParamCoercion(input.json());
        RunStore runStore = new RunStore();
        LiveRunRegistry liveRunRegistry = new LiveRunRegistry();
        RememberedRunInput rememberedRunInput = new RememberedRunInput(service);
        ResumeFormComponent resumeForm = new ResumeFormComponent(input.json());

        WorkflowListPage listPage = new WorkflowListPage(service, input.accessDialog());
        WorkflowPage workflowPage = new WorkflowPage(service, input.accessDialog());
        RunFormPage runFormPage = new RunFormPage(service, rememberedRunInput);
        RunTracePage runTracePage = new RunTracePage(service, runStore, resumeForm);
        this.liveRunExecution = new LiveRunExecution(service, input.runThreadContext(), runTracePage);

        this.endpoints = List.of(
                new WorkflowListUiService(service, listPage, workflowPage),
                new WorkflowEditorUiService(service, workflowPage, new WorkflowStepLookup(new WorkflowMutator()),
                        stepJsonMapper, new StepFormBuilder(stepJsonMapper)),
                new WorkflowParameterUiService(service, workflowPage),
                new WorkflowRunUiService(service, input.runThreadContext(),
                        new SubmittedRunInputReader(paramCoercion, rememberedRunInput), runFormPage, liveRunRegistry,
                        liveRunExecution, runTracePage),
                new WorkflowRunFileUiService(service, new RunFileBrowser(input.browseDirectory())),
                new WorkflowRunTraceUiService(runStore, runTracePage),
                new WorkflowInstanceUiService(service, input.runThreadContext(), paramCoercion, workflowPage,
                        runTracePage, resumeForm, liveRunRegistry));
    }

    public List<Object> endpoints() {
        return endpoints;
    }

    public void mountOn(UiRouter router, UiFilter... aroundTheScreens) {
        for (Object endpoint : endpoints) {
            router.add(bindingOf(endpoint), aroundTheScreens);
        }
        answerRefusals(router);
    }

    public static UiRouter answerRefusals(UiRouter router) {
        return router.onError(NotFoundException.class, notFound -> UiResponse.notFound(notFound.getMessage()));
    }

    @Override
    public void close() {
        liveRunExecution.close();
    }

    private static UiEndpoints bindingOf(Object endpoint) {
        return switch (endpoint) {
            case WorkflowListUiService list -> WorkflowListBinding.bind(list);
            case WorkflowEditorUiService editor -> WorkflowEditorBinding.bind(editor);
            case WorkflowParameterUiService parameter -> WorkflowParameterBinding.bind(parameter);
            case WorkflowRunUiService run -> WorkflowRunBinding.bind(run);
            case WorkflowRunFileUiService runFile -> WorkflowRunFileBinding.bind(runFile);
            case WorkflowRunTraceUiService runTrace -> WorkflowRunTraceBinding.bind(runTrace);
            case WorkflowInstanceUiService instance -> WorkflowInstanceBinding.bind(instance);
            default -> throw new IllegalStateException("No binding for " + endpoint.getClass().getName());
        };
    }
}
