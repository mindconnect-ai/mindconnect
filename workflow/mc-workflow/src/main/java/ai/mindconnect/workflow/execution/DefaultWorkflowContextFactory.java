package ai.mindconnect.workflow.execution;

import ai.mindconnect.script.mini.MiniScriptEngineFactory;
import ai.mindconnect.workflow.scripting.ScriptExecutor;
import ai.mindconnect.workflow.scripting.ScriptExpressionResolver;
import ai.mindconnect.workflow.util.StringVariableReplacer;

import javax.script.ScriptEngineFactory;
import javax.script.ScriptEngineManager;

import java.util.Locale;

/**
 * A {@link WorkflowContextFactory} with the built-in steps, the MiniScript engine
 * and every JSR-223 engine on the classpath registered; {@code jsonMapper} and
 * {@code workflowDefinitionRegistry} stay {@code null} until set.
 * <pre>{@code
 * WorkflowContextFactory factory = new DefaultWorkflowContextFactory();
 * new JavaScriptWorkflowConfigurer().configure(factory);
 * WorkflowExecutorService service = new WorkflowExecutorService(factory);
 * }</pre>
 */
public class DefaultWorkflowContextFactory extends WorkflowContextFactory {

    public DefaultWorkflowContextFactory() {
        setStringVariableReplacer(new StringVariableReplacer());
        setStepInstanceFactory(new StepInstanceFactory());
        setScriptExecutor(new ScriptExecutor());

        getScriptExecutor().register("mini", new MiniScriptEngineFactory());

        // Registered under the primary name so each engine appears in
        // getRegisteredLanguages() and therefore in the UI dropdown.
        ScriptEngineManager mgr = new ScriptEngineManager();
        for (ScriptEngineFactory factory : mgr.getEngineFactories()) {
            String primary = factory.getLanguageName().toLowerCase(Locale.ROOT);
            getScriptExecutor().register(primary, factory);
        }
        CompositeExpressionResolver resolver = new CompositeExpressionResolver(getStringVariableReplacer());
        resolver.add(new ScriptExpressionResolver(getScriptExecutor()));
        setExpressionResolver(resolver);
    }
}
