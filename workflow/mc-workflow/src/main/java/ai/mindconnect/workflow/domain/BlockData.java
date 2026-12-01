package ai.mindconnect.workflow.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** A named group of steps — useful for scoping variables and readability. */
@Data
@EqualsAndHashCode(callSuper = true)
public class BlockData extends BaseStepContainerData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "block";

    @Override
    public String getType() {
        return TYPE;
    }
}
