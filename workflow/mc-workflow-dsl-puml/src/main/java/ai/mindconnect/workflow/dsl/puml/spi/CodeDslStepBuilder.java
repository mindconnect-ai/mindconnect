package ai.mindconnect.workflow.dsl.puml.spi;

import ai.mindconnect.workflow.domain.CodeData;

import java.util.Locale;
import java.util.Map;

/**
 * Builds {@link CodeData} from DSL property lines; a multi-line {@code code}
 * goes between {@code ---code---} markers, {@code result} sets {@code assignResultToVar}.
 */
public class CodeDslStepBuilder implements DslStepBuilder {

    @Override
    public String typeName() {
        return "code";
    }

    @Override
    public CodeData build(String name, Map<String, String> props) {
        CodeData data = new CodeData();
        data.setName(name);
        for (Map.Entry<String, String> entry : props.entrySet()) {
            switch (entry.getKey().toLowerCase(Locale.ROOT)) {
                case "language" -> data.setLanguage(entry.getValue());
                case "code" -> data.setCode(entry.getValue());
                case "wrapinfunction" -> data.setWrapInFunction(Boolean.parseBoolean(entry.getValue()));
                case "injectvariables" -> data.setInjectVariables(Boolean.parseBoolean(entry.getValue()));
                case "exportvariables" -> data.setExportVariables(Boolean.parseBoolean(entry.getValue()));
                case "assign-result", "result" -> data.setAssignResultToVar(entry.getValue());
                default -> { /* ignore unknown */ }
            }
        }
        return data;
    }
}
