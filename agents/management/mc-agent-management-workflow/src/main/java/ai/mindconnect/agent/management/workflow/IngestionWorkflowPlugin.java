package ai.mindconnect.agent.management.workflow;

import java.util.Map;

import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;

/**
 * The runtime's {@link IngestionWorkflow} on the workflow engine: runs a store's ingestion workflow for one file
 * taken into the store or attached to a chat. The store's template, which only the namespace's managers write, is
 * the authority for the workflow it names, so the workflow is read from the registry's own store, which asks no
 * guard for reading. Everything it needs is looked up at each run. Found on the class path.
 */
public final class IngestionWorkflowPlugin implements Plugin {

    @Override
    public String name() {
        return "ingestion-workflow";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(IngestionWorkflow.class, () -> new EngineIngestionWorkflow(registry));
    }

    static final class EngineIngestionWorkflow implements IngestionWorkflow {

        private final PluginRegistry registry;

        EngineIngestionWorkflow(PluginRegistry registry) {
            this.registry = registry;
        }

        @Override
        public String run(String workflowName, Map<String, Object> params) {
            return summarize(execute(workflowName, params, Map.of(WorkflowContext.STORED_WORKFLOW_ID, workflowName)));
        }

        @Override
        public void runInSession(String workflowName, Map<String, Object> params, ToolCallScope scope) {
            WorkflowResult result = execute(workflowName, params,
                    Map.of(ToolCallScope.class.getName(), scope, WorkflowContext.STORED_WORKFLOW_ID, workflowName));
            if (!result.isSuccess()) {
                throw new IllegalStateException("ingestion failed — " + result.failureMessage());
            }
        }

        private WorkflowResult execute(String workflowName, Map<String, Object> params, Map<String, Object> context) {
            WorkflowData workflow = workflow(workflowName);
            return new WorkflowExecutorService(SpiWorkflowContextFactory.create(registry.get(JsonMapperFactory.class)))
                    .withEnvironment(registry.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system).shared()::asMap)
                    .executeWorkflow(workflow, params, context);
        }

        private WorkflowData workflow(String workflowName) {
            WorkflowDataRepository repository = registry.find(WorkflowDataRepository.class).orElseThrow(() ->
                    new IllegalStateException("the workflow engine is not configured in this application."));
            return repository.findById(workflowName).orElseThrow(() ->
                    new IllegalStateException("Ingestion workflow '" + workflowName + "' not found"));
        }

        static String summarize(WorkflowResult result) {
            if (!result.isSuccess()) {
                return "failed — " + result.failureMessage();
            }
            Object confirmation = result.getInstance().getVariableScope().getVariableValue("result");
            return confirmation == null ? "ingested" : String.valueOf(confirmation);
        }
    }
}
