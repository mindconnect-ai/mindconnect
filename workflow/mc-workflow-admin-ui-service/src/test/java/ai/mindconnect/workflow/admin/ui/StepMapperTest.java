package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.VariableAssignment;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StepMapperTest {

    private final StepJsonMapper json = new StepJsonMapper(new JsonMapperFactory(List.of()));

    @Test
    void typed_variable_assignments_arrive_in_the_step() {
        AssignVariablesData step = new AssignVariablesData();

        StepMapper.apply(step, Map.of("variableAssignmentsJson",
                "[ { \"varName\": \"x\", \"expressionOrVarName\": \"1\" } ]"), json);

        assertThat(step.getVariableAssignments()).containsExactly(new VariableAssignment("x", "1"));
    }

    @Test
    void invalid_json_is_rejected_before_anything_is_applied() {
        AssignVariablesData step = new AssignVariablesData();
        step.setName("before");

        assertThatThrownBy(() -> StepMapper.apply(step,
                Map.of("name", "after", "variableAssignmentsJson", "[ { \"varName\": "), json))
                .isInstanceOf(StepJsonMapper.InvalidStepJsonException.class);
        assertThat(step.getName()).isEqualTo("before");
    }

    @Test
    void the_edit_form_shows_the_stored_assignments() {
        AssignVariablesData step = new AssignVariablesData();
        step.setName("assign");
        step.getVariableAssignments().add(new VariableAssignment("total", "mini: a + b"));

        UiField field = new StepFormBuilder(json).build(step, "/wf/step/assign/save", "/wf/step/assign/json")
                .getFields().stream().filter(f -> "variableAssignmentsJson".equals(f.getId()))
                .findFirst().orElseThrow();

        assertThat(json.assignmentsFromJson(String.valueOf(field.getValue())))
                .containsExactly(new VariableAssignment("total", "mini: a + b"));
    }
}
