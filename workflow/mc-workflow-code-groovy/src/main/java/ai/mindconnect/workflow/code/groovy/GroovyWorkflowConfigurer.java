package ai.mindconnect.workflow.code.groovy;

import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.workflow.scripting.ScriptExecutor;
import org.codehaus.groovy.jsr223.GroovyScriptEngineFactory;

/** Registers the Groovy engine under {@code "groovy"} with the shared {@link ScriptExecutor}. */
public final class GroovyWorkflowConfigurer implements WorkflowConfigurer {

    /** No-arg constructor required by {@link java.util.ServiceLoader}. */
    public GroovyWorkflowConfigurer() {
    }

    @Override
    public void configure(WorkflowContextFactory factory) {
        ScriptExecutor executor = getOrCreate(factory);
        GroovyScriptEngineFactory groovyFactory = new GroovyScriptEngineFactory();
        executor.register("groovy", groovyFactory);
    }

    static ScriptExecutor getOrCreate(WorkflowContextFactory factory) {
        if (factory.getScriptExecutor() instanceof ScriptExecutor se) {
            return se;
        }
        ScriptExecutor se = new ScriptExecutor();
        factory.setScriptExecutor(se);
        return se;
    }
}
