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
 * Runs a store's ingestion workflow for one upload into the store, or for one file attached to a chat: the
 * runtime's {@link IngestionWorkflow}, which the REST configuration hands the registry.
 * The workflow engine is optional in a host application: without it a run throws
 * {@link NotConfiguredException}.
 *
 * <p>The store's template, which only the namespace's managers write, is the authority for the workflow it
 * names: whoever may write into the store ingests through it and needs no right on the workflow. So the
 * workflow is read from the runtime's own store, which asks no guard, not from the checked one the host
 * hands its beans; the host's store is asked only where the runtime has none.
 */
public class IngestionWorkflowService implements IngestionWorkflow {

    private final ManagementRuntime runtime;
    /** The host's own workflow store, for a runtime that holds none. */
    private final Optional<WorkflowDataRepository> hostWorkflowStore;

    public IngestionWorkflowService(ManagementRuntime runtime, Optional<WorkflowDataRepository> hostWorkflowStore) {
        this.runtime = runtime;
        this.hostWorkflowStore = hostWorkflowStore;
    }

    /** Runs {@code workflowName} with {@code params}; the outcome as a human-readable line. */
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

    /**
     * The ingestion workflow stored under {@code workflowName}, whoever asks.
     *
     * @throws NotConfiguredException without a workflow engine
     * @throws IllegalStateException  where no such workflow is stored
     */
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

    /** The installation's environment variables; the process's where it has none of its own. */
    private EnvVarResolver environment() {
        return runtime.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system);
    }

    private JsonMapperFactory jsonMapperFactory() {
        return runtime.get(JsonMapperFactory.class);
    }

    /** Human-readable outcome of an ingestion-workflow run. */
    static String summarize(WorkflowResult result) {
        if (!result.isSuccess()) {
            return "failed — " + result.failureMessage();
        }
        // The seed workflow assigns vector_upsert's confirmation to 'result'.
        Object confirmation = result.getInstance().getVariableScope().getVariableValue("result");
        return confirmation == null ? "ingested" : String.valueOf(confirmation);
    }
}
