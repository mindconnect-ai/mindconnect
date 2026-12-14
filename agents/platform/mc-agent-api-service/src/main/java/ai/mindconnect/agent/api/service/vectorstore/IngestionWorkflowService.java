package ai.mindconnect.agent.api.service.vectorstore;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;

/**
 * The runtime's {@link IngestionWorkflow} on the workflow engine, which the REST configuration hands the registry:
 * runs a store's ingestion workflow for one file taken into the store or attached to a chat, and throws
 * {@link NotConfiguredException} without the engine. The store's template, which only the namespace's managers
 * write, is the authority for the workflow it names, so the workflow is read from the runtime's own store, which
 * asks no guard, and from the host's only where the runtime has none.
 */
public class IngestionWorkflowService implements IngestionWorkflow {

    private final ManagementRuntime runtime;
    private final Optional<WorkflowDataRepository> hostWorkflowStore;

    public IngestionWorkflowService(ManagementRuntime runtime, Optional<WorkflowDataRepository> hostWorkflowStore) {
        this.runtime = runtime;
        this.hostWorkflowStore = hostWorkflowStore;
    }

    @Override
    public String run(String workflowName, Map<String, Object> params) {
        return summarize(execute(workflowName, params, Map.of(WorkflowContext.STORED_WORKFLOW_ID, workflowName)));
    }

    @Override
    public void runInSession(String workflowName, Map<String, Object> params, ToolCallScope scope) {
        WorkflowResult result;
        try {
            result = execute(workflowName, params,
                    Map.of(ToolCallScope.class.getName(), scope, WorkflowContext.STORED_WORKFLOW_ID, workflowName));
        } catch (NotConfiguredException e) {
            throw new IllegalStateException("the workflow engine is not configured in this application.");
        }
        if (!result.isSuccess()) {
            throw new IllegalStateException("ingestion failed — " + result.failureMessage());
        }
    }

    private WorkflowResult execute(String workflowName, Map<String, Object> params, Map<String, Object> context) {
        WorkflowData workflow = workflow(workflowName);
        return new WorkflowExecutorService(SpiWorkflowContextFactory.create(jsonMapperFactory()))
                .withEnvironment(environment().shared()::asMap)
                .executeWorkflow(workflow, params, context);
    }

    private WorkflowData workflow(String workflowName) {
        WorkflowDataRepository repository = runtimeWorkflowStore()
                .or(() -> hostWorkflowStore)
                .orElseThrow(() -> new NotConfiguredException("Workflow engine"));
        return repository.findById(workflowName).orElseThrow(() ->
                new IllegalStateException("Ingestion workflow '" + workflowName + "' not found"));
    }

    private Optional<WorkflowDataRepository> runtimeWorkflowStore() {
        return runtime.find(WorkflowDataRepository.class);
    }

    private EnvVarResolver environment() {
        return runtime.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system);
    }

    private JsonMapperFactory jsonMapperFactory() {
        return runtime.get(JsonMapperFactory.class);
    }

    static String summarize(WorkflowResult result) {
        if (!result.isSuccess()) {
            return "failed — " + result.failureMessage();
        }
        Object confirmation = result.getInstance().getVariableScope().getVariableValue("result");
        return confirmation == null ? "ingested" : String.valueOf(confirmation);
    }
}
