package ai.mindconnect.agentrest.service;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Runs a store's ingestion workflow for one upload, as the REST API and the admin UI start it.
 * The workflow engine is optional in a host application: without it a run throws
 * {@link NotConfiguredException}.
 */
@Component
public class IngestionWorkflowExecution {

    private final ObjectProvider<WorkflowDataRepository> workflowsProvider;
    /** The environment a workflow's steps read. */
    private final EnvVarResolver environment;
    /** The host's mapper factory, for the workflow's JSON support. */
    private final PluginRegistry pluginRegistry;

    public IngestionWorkflowExecution(ObjectProvider<WorkflowDataRepository> workflowsProvider,
                                      ObjectProvider<EnvVarResolver> environment, PluginRegistry pluginRegistry) {
        this.workflowsProvider = workflowsProvider;
        this.environment = environment.getIfAvailable(EnvVarResolver::system);
        this.pluginRegistry = pluginRegistry;
    }

    /** Runs {@code workflowName} with {@code params}; the outcome as a human-readable line. */
    public String run(String workflowName, Map<String, Object> params) {
        WorkflowDataRepository repository = workflowsProvider.getIfAvailable();
        if (repository == null) throw new NotConfiguredException("Workflow engine");
        var workflow = repository.findById(workflowName).orElseThrow(() ->
                new IllegalStateException("Ingestion workflow '" + workflowName + "' not found"));
        WorkflowResult result = new WorkflowExecutorService(
                SpiWorkflowContextFactory.create(pluginRegistry.get(JsonMapperFactory.class)))
                .withEnvironment(environment.shared()::asMap)
                .executeWorkflow(workflow, params, Map.of(WorkflowContext.STORED_WORKFLOW_ID, workflowName));
        return summarize(result);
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
