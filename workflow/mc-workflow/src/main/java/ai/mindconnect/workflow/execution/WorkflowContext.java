package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.util.StringVariableReplacer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The collaborators every step of one run shares, wired without a framework. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class WorkflowContext {

    /**
     * The {@link #getAttributes() attribute} under which the host names the id the run's workflow is stored
     * under, a string; absent for a workflow stored nowhere.
     */
    public static final String STORED_WORKFLOW_ID = "workflow.storedId";

    private String id;

    private String baseDir;

    private CompositeExpressionResolver expressionResolver;
    private StringVariableReplacer stringVariableReplacer;
    private Object scriptExecutor;
    private StepInstanceFactory stepInstanceFactory;

    private Writer scriptOutputWriter;
    private JsonMapper jsonMapper;
    private WorkflowDefinitionRegistry workflowDefinitionRegistry;

    @Builder.Default
    private List<WorkflowEventListener> eventListeners = new ArrayList<>();

    /**
     * Values the host hands one run for its own steps (on whose behalf it runs,
     * for instance) without the engine knowing their types. Parallel for-each
     * blocks and called workflows share them; they are not snapshotted, so a
     * resumed run starts without them.
     */
    @Builder.Default
    private Map<String, Object> attributes = new ConcurrentHashMap<>();

    public void addEventListener(WorkflowEventListener listener) {
        eventListeners.add(listener);
    }

    public boolean removeEventListener(WorkflowEventListener listener) {
        return eventListeners.remove(listener);
    }

    public Object getAttribute(String key) {
        return attributeMap().get(key);
    }

    /** A {@code null} value removes the attribute. */
    public void setAttribute(String key, Object value) {
        if (value == null) {
            attributeMap().remove(key);
        } else {
            attributeMap().put(key, value);
        }
    }

    /**
     * The attribute stored under the type's name, when it holds a value of
     * that type — the convention for attributes that are one typed object.
     */
    public <T> T getAttribute(Class<T> type) {
        Object value = attributeMap().get(type.getName());
        return type.isInstance(value) ? type.cast(value) : null;
    }

    private Map<String, Object> attributeMap() {
        if (attributes == null) {
            attributes = new ConcurrentHashMap<>();
        }
        return attributes;
    }

    public void fireBeforeStepExecute(StepInstance<?> stepInstance) {
        eventListeners.forEach(l -> l.beforeStepExecute(stepInstance));
    }

    public void fireAfterStepExecute(StepInstance<?> stepInstance) {
        eventListeners.forEach(l -> l.afterStepExecute(stepInstance));
    }

    public void fireOnStepExecuteError(StepInstance<?> stepInstance, Exception ex) {
        eventListeners.forEach(l -> l.onStepExecuteError(stepInstance, ex));
    }
}
