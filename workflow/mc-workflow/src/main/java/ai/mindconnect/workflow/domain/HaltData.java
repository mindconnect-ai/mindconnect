package ai.mindconnect.workflow.domain;

import ai.mindconnect.schema.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Suspends the workflow until someone continues it, so a workflow can wait for
 * the outside world (an approval, a human); the resume params land in the root
 * scope, where the steps after the halt read them like any other variable.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class HaltData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "halt";

    @Override
    public String getType() {
        return TYPE;
    }

    /** Optional boolean expression — only halts when this evaluates to true. */
    private String condition;

    /** Whether to propagate the resolved result upward on halt. */
    private boolean returnResult = true;

    /** Expression whose value becomes the workflow result on halt. */
    private String returnResultExpression;

    /** Step name to resume from on continuation. Null continues at the next step. */
    private String next;

    /**
     * The inputs this halt waits for, as an object {@link Schema}, so a caller can
     * render a form or hand it to an LLM via {@link Schema#toMap()}. Purely
     * declarative: the engine assigns whatever params a resume hands it.
     */
    private Schema resumeParams = Schema.object();
}
