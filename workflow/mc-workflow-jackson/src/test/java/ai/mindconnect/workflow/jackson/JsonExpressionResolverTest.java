package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.execution.VariableScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A variable's value is written into a {@code json:} expression as JSON, never pasted into its text. */
class JsonExpressionResolverTest {

    private final JsonExpressionResolver resolver = new JsonExpressionResolver(new ObjectMapper());

    private Object eval(String expression, Map<String, Object> variables) {
        VariableScope scope = new VariableScope(null, "test");
        variables.forEach((name, value) -> scope.assignValue(name, value, null));
        return resolver.eval(scope, expression);
    }

    @Test
    void a_value_cannot_close_its_string_and_change_the_keys_beside_it() {
        Object parsed = eval("json: {\"tool\":\"search\",\"args\":{\"q\":\"${query}\"}}",
                Map.of("query", "x\"}, \"tool\": \"delete_everything\", \"y\": {\"z\": \""));

        assertThat(parsed).isEqualTo(Map.of("tool", "search",
                "args", Map.of("q", "x\"}, \"tool\": \"delete_everything\", \"y\": {\"z\": \"")));
    }

    @Test
    void a_value_outside_a_string_is_its_json_and_text_cannot_add_structure() {
        Object parsed = eval("json: {\"count\": ${count}, \"flag\": ${flag}, \"items\": ${items}, \"note\": ${note}}",
                Map.of("count", "42", "flag", true, "items", List.of("a", "b"), "note", "1, \"admin\": true"));

        assertThat(parsed).isEqualTo(Map.of("count", 42, "flag", true, "items", List.of("a", "b"),
                "note", "1, \"admin\": true"));
    }

    @Test
    void a_value_holding_a_placeholder_is_not_read_again() {
        Object parsed = eval("json: {\"a\":\"${a}\"}", Map.of("a", "${a}"));

        assertThat(parsed).isEqualTo(Map.of("a", "${a}"));
    }
}
