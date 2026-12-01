package ai.mindconnect.workflow.dsl.puml.spi;

import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.VariableAssignment;

import java.util.Map;

/**
 * Builds {@link AssignVariablesData}: every property becomes an assignment,
 * except the reserved key {@code result}, which sets {@code assignResultToVar}.
 */
public class AssignDslStepBuilder implements DslStepBuilder {

    @Override
    public String typeName() {
        return "assign";
    }

    @Override
    public AssignVariablesData build(String name, Map<String, String> props) {
        AssignVariablesData data = new AssignVariablesData();
        data.setName(name);
        for (Map.Entry<String, String> entry : props.entrySet()) {
            if ("assign-result".equalsIgnoreCase(entry.getKey()) || "result".equalsIgnoreCase(entry.getKey())) {
                data.setAssignResultToVar(entry.getValue());
            } else {
                data.getVariableAssignments().add(
                        new VariableAssignment(entry.getKey(), entry.getValue()));
            }
        }
        return data;
    }
}
