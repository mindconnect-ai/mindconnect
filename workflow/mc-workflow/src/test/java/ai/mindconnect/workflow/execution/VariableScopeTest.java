package ai.mindconnect.workflow.execution;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VariableScopeTest {

    @Test
    void a_variable_assigned_in_a_loop_keeps_only_its_last_value() {
        VariableScope scope = new VariableScope(null, "test");
        VariableScope.Variable variable = null;

        for (int pass = 0; pass < 1000; pass++) {
            variable = scope.assignValue("item", "value " + pass, null);
        }

        assertThat(scope.getVariableValue("item")).isEqualTo("value 999");
        assertThat(variable.getHistoryList()).isEmpty();
    }
}
