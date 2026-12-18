package ai.mindconnect.workflow.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * A script step: runs {@code code} in the JSR-223 engine registered under
 * {@code language} ({@code mini} built in, others from the mc-workflow-code-*
 * modules) with the workflow variables as bindings.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CodeData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "code";

    @Override
    public String getType() {
        return TYPE;
    }

    /** JSR-223 engine name. */
    private String language = "javascript";

    /** A complete script fragment; the last evaluated expression is the result. */
    private String code;

    /** Wraps {@code code} in a function so {@code return} works in single-expression scripts. */
    private boolean wrapInFunction = false;

    /** Injects the workflow variables into the script's bindings so the script reads them by name. */
    private boolean injectVariables = true;

    /** Propagates variables the script writes to the bindings back into the workflow's scope. */
    private boolean exportVariables = true;
}
