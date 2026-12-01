package ai.mindconnect.workflow.domain;

/**
 * Root marker interface for all step configuration objects.
 * Intentionally free of serialization annotations — wire format is the
 * responsibility of an optional serialization module (e.g. mc-workflow-jackson).
 *
 * <p>A step type that is stored lists its class in
 * {@code META-INF/services/ai.mindconnect.workflow.domain.StepData}, so a stored
 * workflow can name it by {@link #getType()} instead of by its class.
 */
public interface StepData {

    /**
     * The step type's id, e.g. "foreach", "if", "httpcall": what a stored workflow,
     * the DSL and the admin name it by. Unique among step types, and fixed: a stored
     * workflow names its steps by it.
     */
    String getType();

    /** Logical name / id of this step — used for jumpTo and result assignment. */
    String getName();

    void setName(String name);

    /**
     * When non-null, the step result is assigned to a variable with this name
     * in the enclosing scope after successful execution.
     */
    String getAssignResultToVar();

    void setAssignResultToVar(String assignResultToVar);
}
