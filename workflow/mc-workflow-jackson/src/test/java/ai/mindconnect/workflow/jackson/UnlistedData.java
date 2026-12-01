package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.BaseStepData;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** A step a plugin brings without registering its type: stored under its class name. */
@Data
@EqualsAndHashCode(callSuper = true)
public class UnlistedData extends BaseStepData {

    private String text;
}
