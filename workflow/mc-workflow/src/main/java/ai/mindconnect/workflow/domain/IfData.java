package ai.mindconnect.workflow.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Conditional branching step. Each branch is a self-contained {@link BlockData},
 * so no {@link JumpToData} is needed: execution continues after the if once the
 * chosen block finishes.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class IfData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "if";

    @Override
    public String getType() {
        return TYPE;
    }

    @Data
    public static class Condition {
        /** Boolean expression evaluated against the current variable scope. */
        private String condition;
        private BlockData thenBlock;
    }

    /** Conditions evaluated in order; the first matching one wins. */
    private Condition[] conditions = new Condition[0];

    /** Executed when no condition matches. May be {@code null}. */
    private BlockData elseBlock;

    public void setConditions(Condition... conditions) {
        this.conditions = conditions;
    }
}
