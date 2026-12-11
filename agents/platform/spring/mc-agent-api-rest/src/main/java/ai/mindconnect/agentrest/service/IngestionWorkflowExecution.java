package ai.mindconnect.agentrest.service;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

/**
 * Runs a store's ingestion workflow for one upload, as the REST API and the admin UI start it.
 * The workflow engine is optional in a host application: without it a run throws
 * {@link NotConfiguredException}.
 *
 * <p>The store's template, which only the namespace's managers write, is the authority for the workflow it
 * names: whoever may write into the store ingests through it and needs no right on the workflow. So the
 * workflow is read from the registry's own store, which asks no guard, not from the checked one the host
 * hands out.
 */
@Component
public class IngestionWorkflowExecution {

    /** The host's own workflow store, for a host whose registry holds none. */
    private final ObjectProvider<WorkflowDataRepository> workflowsProvider;
    /** The environment a workflow's steps read. */
    private final EnvVarResolver environment;
    /** The unchecked workflow store, and the host's mapper factory for the workflow's JSON support. */
    private final PluginRegistry pluginRegistry;

    public IngestionWorkflowExecution(ObjectProvider<WorkflowDataRepository> workflowsProvider,
                                      ObjectProvider<EnvVarResolver> environment, PluginRegistry pluginRegistry) {
        this.workflowsProvider = workflowsProvider;
        this.environment = environment.getIfAvailable(EnvVarResolver::system);
        this.pluginRegistry = pluginRegistry;
    }

    /** Runs {@code workflowName} with {@code params}; the outcome as a human-readable line. */
    public String run(String workflowName, Map<String, Object> params) {
        WorkflowData workflow = workflow(workflowName);
        WorkflowResult result = new WorkflowExecutorService(
                SpiWorkflowContextFactory.create(pluginRegistry.get(JsonMapperFactory.class)))
                .withEnvironment(environment.shared()::asMap)
                .executeWorkflow(workflow, params, Map.of(WorkflowContext.STORED_WORKFLOW_ID, workflowName));
        return summarize(result);
    }

    /**
     * The ingestion workflow stored under {@code workflowName}, whoever asks.
     *
     * @throws NotConfiguredException without a workflow engine
     * @throws IllegalStateException  where no such workflow is stored
     */
    public WorkflowData workflow(String workflowName) {
        WorkflowDataRepository repository = pluginRegistry.find(WorkflowDataRepository.class)
                .or(() -> Optional.ofNullable(workflowsProvider.getIfAvailable()))
                .orElseThrow(() -> new NotConfiguredException("Workflow engine"));
        return repository.findById(workflowName).orElseThrow(() ->
                new IllegalStateException("Ingestion workflow '" + workflowName + "' not found"));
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
