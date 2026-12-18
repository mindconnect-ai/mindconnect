package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.BaseStepData;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** A step a plugin brings, registered in this module's test {@code META-INF/services}. */
@Data
@EqualsAndHashCode(callSuper = true)
public class UppercaseData extends BaseStepData {

    public static final String TYPE = "uppercase";

    private String text;

    @Override
    public String getType() {
        return TYPE;
    }
}
