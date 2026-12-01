package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.execution.ExpressionResolver;
import ai.mindconnect.workflow.execution.VariableScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * An {@link ExpressionResolver} that parses a JSON string literal.
 *
 * <p>Expressions are recognised by the {@code json:} prefix:
 * <pre>
 *   json: {"name":"David","age":40}    → LinkedHashMap
 *   json: [1, 2, 3]                    → ArrayList
 *   json: "hello"                      → String
 *   json: 42                           → Integer / Long
 *   json: true                         → Boolean
 * </pre>
 *
 * <p>This is useful for supplying structured objects as workflow input
 * parameters from the UI or command-line without needing a scripting engine.
 * For example, passing an input parameter value of
 * {@code json: {"items":["a","b"]}} will parse and inject the map directly
 * into the workflow variable scope.
 *
 * <p>Variable substitution ({@code ${var}}) is applied to the JSON string
 * <em>before</em> parsing so dynamic values can be embedded:
 * <pre>
 *   json: {"user":"${username}", "count": ${count}}
 * </pre>
 * A value is written as JSON, never pasted: inside a string it is escaped, elsewhere it is the
 * value's JSON (a number, a boolean, a list, an object, or a quoted string). A value that came from
 * a model or a user can therefore never close the string it stands in and add keys or change the
 * ones beside it.
 */
public class JsonExpressionResolver implements ExpressionResolver {

    static final String PREFIX = "json:";

    private final ObjectMapper mapper;

    public JsonExpressionResolver(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    // -----------------------------------------------------------------------
    // ExpressionResolver
    // -----------------------------------------------------------------------

    @Override
    public boolean containsExpression(Object value) {
        if (!(value instanceof String s)) return false;
        return s.stripLeading().startsWith(PREFIX);
    }

    @Override
    public String extractExpression(String expression) {
        int colon = expression.indexOf(':');
        return colon >= 0 ? expression.substring(colon + 1).trim() : expression;
    }

    @Override
    public Object eval(VariableScope variableScope, String expressionString) {
        String json = extractExpression(expressionString);

        // Substitute ${var} placeholders before parsing so callers can embed
        // dynamic values, e.g.  json: {"name":"${firstName}"}
        if (variableScope != null) {
            json = replaceVars(json, variableScope, mapper);
        }

        try {
            return mapper.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(
                    "json: expression is not valid JSON: " + e.getOriginalMessage()
                    + "\n  Input was: " + json, e);
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /**
     * Replaces each {@code ${varName}} of the template, read once from left to right: what a value
     * holds is not read again, so a value containing {@code ${…}} stays text.
     */
    private static String replaceVars(String template, VariableScope scope, ObjectMapper mapper) {
        StringBuilder out = new StringBuilder();
        boolean inString = false;
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            int end = c == '$' && template.startsWith("${", i) ? template.indexOf('}', i) : -1;
            if (end >= 0) {
                Object val = scope.getVariableValue(template.substring(i + 2, end));
                out.append(inString ? inString(val, mapper) : literal(val, mapper));
                i = end + 1;
                continue;
            }
            if (inString && c == '\\' && i + 1 < template.length()) {
                out.append(c).append(template.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '"') inString = !inString;
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /** The value's text escaped for the inside of a JSON string; nothing for no value. */
    private static String inString(Object val, ObjectMapper mapper) {
        if (val == null) return "";
        String quoted = json(val.toString(), mapper);
        return quoted.substring(1, quoted.length() - 1);
    }

    /**
     * The value as JSON. A text that is a JSON number or boolean stays one, as a pasted value did;
     * any other text is a string, so it cannot add structure.
     */
    private static String literal(Object val, ObjectMapper mapper) {
        if (val instanceof String text && text.strip().matches("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?|true|false|null")) {
            return text.strip();
        }
        return json(val, mapper);
    }

    private static String json(Object val, ObjectMapper mapper) {
        try {
            return mapper.writeValueAsString(val);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("json: expression cannot write a variable's value as JSON: "
                    + e.getOriginalMessage(), e);
        }
    }
}
