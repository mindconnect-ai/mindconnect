package ai.mindconnect.workflow.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** Unconditionally jumps to the named step within the same container. */
@Data
@EqualsAndHashCode(callSuper = true)
public class JumpToData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "jumpto";

    @Override
    public String getType() {
        return TYPE;
    }

    /** Name (or expression resolving to a name) of the target step. */
    private String jumpTo;
}
