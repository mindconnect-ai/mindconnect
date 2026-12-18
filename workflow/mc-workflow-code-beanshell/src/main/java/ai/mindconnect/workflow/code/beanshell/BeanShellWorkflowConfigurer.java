package ai.mindconnect.workflow.code.beanshell;

import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.workflow.scripting.ScriptExecutor;
import bsh.engine.BshScriptEngineFactory;

/** Registers the BeanShell engine under {@code "beanshell"} and {@code "bsh"} with the shared {@link ScriptExecutor}. */
public final class BeanShellWorkflowConfigurer implements WorkflowConfigurer {

    /** No-arg constructor required by {@link java.util.ServiceLoader}. */
    public BeanShellWorkflowConfigurer() {}

    @Override
    public void configure(WorkflowContextFactory factory) {
        ScriptExecutor executor = getOrCreate(factory);
        BshScriptEngineFactory bshFactory = new BshScriptEngineFactory();
        executor.register("beanshell", bshFactory);
        executor.register("bsh",       bshFactory);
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
