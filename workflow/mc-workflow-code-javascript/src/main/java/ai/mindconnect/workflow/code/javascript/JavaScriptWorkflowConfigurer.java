package ai.mindconnect.workflow.code.javascript;

import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.workflow.scripting.ScriptExecutor;
import com.oracle.truffle.js.scriptengine.GraalJSEngineFactory;

/**
 * Registers the GraalJS engine under {@code "javascript"}, {@code "js"} and
 * {@code "graal.js"} with the shared {@link ScriptExecutor}.
 */
public final class JavaScriptWorkflowConfigurer implements WorkflowConfigurer {

    /** No-arg constructor required by {@link java.util.ServiceLoader}. */
    public JavaScriptWorkflowConfigurer() {}

    @Override
    public void configure(WorkflowContextFactory factory) {
        ScriptExecutor executor = getOrCreate(factory);
        GraalJSEngineFactory graalFactory = new GraalJSEngineFactory();
        executor.register("javascript", graalFactory);
        executor.register("js",         graalFactory);
        executor.register("graal.js",   graalFactory);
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
