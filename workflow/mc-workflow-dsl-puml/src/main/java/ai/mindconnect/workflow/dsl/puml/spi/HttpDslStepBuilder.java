package ai.mindconnect.workflow.dsl.puml.spi;

import ai.mindconnect.workflow.domain.VariableAssignment;
import ai.mindconnect.workflow.domain.HttpCallData;

import java.util.Locale;
import java.util.Map;

/**
 * Builds {@link HttpCallData} from DSL property lines; {@code header.<name>} adds a
 * request header, {@code result} sets {@code assignResultToVar}.
 */
public class HttpDslStepBuilder implements DslStepBuilder {

    private static final String HEADER_PREFIX = "header.";

    @Override
    public String typeName() {
        return "http";
    }

    @Override
    public HttpCallData build(String name, Map<String, String> props) {
        HttpCallData data = new HttpCallData();
        data.setName(name);
        for (Map.Entry<String, String> entry : props.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key.toLowerCase(Locale.ROOT).startsWith(HEADER_PREFIX)) {
                String headerName = key.substring(HEADER_PREFIX.length());
                data.getHeaders().add(new VariableAssignment(headerName, value));
            } else {
                switch (key.toLowerCase(Locale.ROOT)) {
                    case "url" -> data.setUrl(value);
                    case "method" -> data.setMethod(value.toUpperCase(Locale.ROOT));
                    case "body" -> data.setBody(value);
                    case "contenttype" -> data.setContentType(value);
                    case "failonerror" -> data.setFailOnError(Boolean.parseBoolean(value));
                    case "timeoutms" -> data.setTimeoutMs(Integer.parseInt(value));
                    case "statuscodevar" -> data.setStatusCodeVar(value);
                    case "responseheadersvar" -> data.setResponseHeadersVar(value);
                    case "assign-result", "result" -> data.setAssignResultToVar(value);
                    default -> { /* ignore unknown */ }
                }
            }
        }
        return data;
    }
}
