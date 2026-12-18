package ai.mindconnect.workflow.scripting;

import ai.mindconnect.workflow.execution.VariableScope;

import javax.script.Bindings;
import java.util.*;

/**
 * JSR-223 {@link Bindings} backed by the live {@link VariableScope}, so a
 * variable a script writes is visible in the workflow without an export step.
 */
public class VariableScopeBinding implements Bindings {

    private final VariableScope variableScope;

    public VariableScopeBinding(VariableScope variableScope) {
        this.variableScope = variableScope;
    }

    @Override
    public Object put(String name, Object value) {
        variableScope.assignValue(name, value, null);
        return value;
    }

    @Override
    public void putAll(Map<? extends String, ?> toMerge) {
        if (toMerge != null) {
            toMerge.forEach((k, v) -> variableScope.assignValue(k, v, null));
        }
    }

    @Override
    public Object get(Object key) {
        return variableScope.getVariableValue((String) key);
    }

    @Override
    public boolean containsKey(Object key) {
        return variableScope.getVariableValueMap().containsKey(key);
    }

    @Override
    public boolean containsValue(Object value) {
        return variableScope.getVariableValueMap().containsValue(value);
    }

    @Override
    public Set<String> keySet() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(variableScope.getVariableValueMap().keySet()));
    }

    @Override
    public Collection<Object> values() {
        return Collections.unmodifiableList(new ArrayList<>(variableScope.getVariableValueMap().values()));
    }

    @Override
    public Set<Map.Entry<String, Object>> entrySet() {
        return Collections.unmodifiableSet(new LinkedHashMap<>(variableScope.getVariableValueMap()).entrySet());
    }

    @Override
    public Object remove(Object key) {
        return null;
    }

    @Override
    public void clear() {
    }

    @Override
    public int size() {
        return variableScope.getVariableValueMap().size();
    }

    @Override
    public boolean isEmpty() {
        return variableScope.getVariableValueMap().isEmpty();
    }
}
