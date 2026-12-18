package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.scripting.ScriptExecutor;
import ai.mindconnect.workflow.util.StringVariableReplacer;
import lombok.Data;

import java.io.Writer;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

/** Produces {@link WorkflowContext} instances with a shared configuration. */
@Data
public class WorkflowContextFactory {

    private String baseDir;
    private CompositeExpressionResolver expressionResolver;
    private StringVariableReplacer stringVariableReplacer;
    private StepInstanceFactory stepInstanceFactory;
    private JsonMapper jsonMapper;
    private WorkflowDefinitionRegistry workflowDefinitionRegistry;

    /** The script engines code steps and script expressions share; language modules register theirs here. */
    private ScriptExecutor scriptExecutor;

    private Writer scriptOutputWriter;

    public WorkflowContext instantiate(String id) {
        return new WorkflowContext(
                id,
                baseDir,
                expressionResolver,
                stringVariableReplacer,
                scriptExecutor,
                stepInstanceFactory,
                scriptOutputWriter,
                jsonMapper,
                workflowDefinitionRegistry,
                new ArrayList<>(),
                new ConcurrentHashMap<>()
        );
    }
}
