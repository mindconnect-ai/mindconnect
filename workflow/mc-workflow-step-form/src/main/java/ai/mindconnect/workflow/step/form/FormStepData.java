package ai.mindconnect.workflow.step.form;

import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.workflow.domain.HaltData;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * A halt that carries the form (a semantic-ui {@link UiNode}) the admin shows
 * while the run waits; it lives outside the engine because the engine has no UI
 * dependency. To the engine it is just a {@link HaltData}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class FormStepData extends HaltData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "formstep";

    @Override
    public String getType() {
        return TYPE;
    }

    /**
     * Typically a {@code UiForm} with the fields to collect; the admin appends the
     * "Continue" action, since only it knows the resume URL.
     */
    private UiNode form;

    /**
     * The name of a variable holding a UiNode-shaped form (map or JSON string)
     * built at runtime, for forms whose fields depend on runtime data. Wins over
     * {@link #form} when both are set.
     */
    private String formFrom;
}
