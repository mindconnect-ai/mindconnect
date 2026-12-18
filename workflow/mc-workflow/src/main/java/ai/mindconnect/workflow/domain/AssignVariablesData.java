package ai.mindconnect.workflow.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

/** Assigns one or more variables in the parent scope. */
@Data
@EqualsAndHashCode(callSuper = true)
public class AssignVariablesData extends BaseStepData {

    /** The type id the step is stored and shown under; it stays when the class is renamed. */
    public static final String TYPE = "assignvariables";

    @Override
    public String getType() {
        return TYPE;
    }

    private List<VariableAssignment> variableAssignments = new ArrayList<>();
}
