package ai.mindconnect.workflow.scripting;

import ai.mindconnect.workflow.execution.CodeStep;
import ai.mindconnect.workflow.execution.CodeStepException;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;

import javax.script.*;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Registry and evaluator for JSR-223 script engines. {@link CodeStep} and
 * {@link ScriptExpressionResolver} share the one instance from the
 * {@link WorkflowContextFactory}, so the engines are configured once.
 * Unregistered languages fall back to {@link ScriptEngineManager} discovery.
 */
public class ScriptExecutor {

    private final Map<String, ScriptEngineFactory> factoryByName = new LinkedHashMap<>();
    private final Map<String, ScriptEngine> engineCache = new LinkedHashMap<>();
    private final ScriptEngineManager fallbackManager = new ScriptEngineManager();

    /** Call once per alias to register one engine under several names. */
    public void register(String name, ScriptEngineFactory factory) {
        factoryByName.put(name, factory);
    }

    public Set<String> getRegisteredLanguages() {
        return Collections.unmodifiableSet(factoryByName.keySet());
    }

    /**
     * @throws CodeStepException if no engine can be found
     */
    public ScriptEngine getEngine(String language) {
        return engineCache.computeIfAbsent(language, this::createEngine);
    }

    private ScriptEngine createEngine(String language) {
        ScriptEngineFactory factory = factoryByName.get(language);
        if (factory != null) {
            return factory.getScriptEngine();
        }

        ScriptEngine engine = fallbackManager.getEngineByName(language);
        if (engine == null) engine = fallbackManager.getEngineByExtension(language);
        if (engine == null) engine = fallbackManager.getEngineByMimeType(language);

        if (engine == null) {
            throw new CodeStepException(language, "",
                    new IllegalArgumentException(
                            "No JSR-223 ScriptEngine found for language '" + language + "'. "
                            + "Register an engine via ScriptExecutor.register() or add the "
                            + "engine jar to the classpath."));
        }
        return engine;
    }

    /**
     * @throws CodeStepException on engine-not-found or script errors
     */
    public Object eval(String language, String expression, Bindings bindings) {
        ScriptEngine engine = getEngine(language);
        engine.setBindings(bindings, ScriptContext.ENGINE_SCOPE);
        try {
            return engine.eval(expression);
        } catch (ScriptException ex) {
            throw new CodeStepException(language, expression, ex);
        } finally {
            engine.setBindings(engine.createBindings(), ScriptContext.ENGINE_SCOPE);
        }
    }
}
