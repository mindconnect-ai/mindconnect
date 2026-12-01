package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.CodeData;
import ai.mindconnect.workflow.scripting.ScriptEngineProvider;
import ai.mindconnect.workflow.scripting.ScriptExecutor;

import javax.script.Bindings;
import javax.script.ScriptEngine;
import java.io.Writer;
import java.util.Map;

/**
 * Runs a CodeData script in the engine the context's {@link ScriptExecutor} holds for its language.
 *
 * @param <T> concrete {@link CodeData} subtype this step is configured by
 */
public class CodeStep<T extends CodeData> extends BaseStepInstance<T> {

    /** {@code null} when none is configured. */
    protected ScriptExecutor getScriptExecutor() {
        if (getWorkflowContext() == null) return null;
        Object raw = getWorkflowContext().getScriptExecutor();
        return raw instanceof ScriptExecutor se ? se : null;
    }

    /** Used when no {@link ScriptExecutor} is in the context; tests override it to supply a mock engine. */
    protected ScriptEngineProvider buildFallbackProvider() {
        return new ScriptEngineProvider();
    }

    private ScriptEngine resolveEngine(String language) {
        ScriptExecutor executor = getScriptExecutor();
        if (executor != null) {
            return executor.getEngine(language);
        }
        return buildFallbackProvider().getEngine(language);
    }

    @Override
    public void execute() throws Exception {
        CodeData cfg = getConfig();
        String language = cfg.getLanguage() != null ? cfg.getLanguage() : "javascript";
        String code     = cfg.getCode();

        if (code == null || code.isBlank()) {
            logDebug("code is empty — skipping");
            setResult(null);
            return;
        }

        logDebug("executing %s code (%d chars)", language, code.length());

        String script = cfg.isWrapInFunction()
                ? "(function(){ return " + code + "; })()"
                : code;

        Object result;
        Bindings bindings;
        try {
            ScriptEngine engine = resolveEngine(language);
            // The engine's own bindings, fresh per execution: GraalJS reflects script
            // globals only into bindings it created itself, and a fresh instance keeps
            // executions isolated although the engine is cached per language.
            bindings = engine.createBindings();
            if (cfg.isInjectVariables()) {
                injectVariables(bindings);
            }
            result = engine.eval(script, bindings);
        } catch (CodeStepException ex) {
            throw ex; // already wrapped
        } catch (Exception ex) {
            throw new CodeStepException(language, code, ex);
        }

        logDebug("code result: %s", result);

        if (cfg.isExportVariables()) {
            exportVariables(bindings);
        }

        setResult(result);
    }

    private void injectVariables(Bindings bindings) {
        // An unset ForEach indexVar is stored under a null name, and GraalJS bindings reject null keys.
        for (Map.Entry<String, Object> entry : getVariableScope().getVariableValueMap().entrySet()) {
            if (entry.getKey() != null && !entry.getKey().isBlank()) {
                bindings.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private void exportVariables(Bindings bindings) {
        Map<String, Object> before = getVariableScope().getVariableValueMap();
        for (Map.Entry<String, Object> entry : bindings.entrySet()) {
            String key   = entry.getKey();
            Object value = entry.getValue();
            boolean isNewOrChanged = !before.containsKey(key)
                    || !objectEquals(before.get(key), value);
            if (isNewOrChanged) {
                getVariableScope().assignValueToParentScope(key, value, null);
                logDebug("exported variable: %s = %s", key, value);
            }
        }
    }

    private boolean objectEquals(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.equals(b);
    }
}
