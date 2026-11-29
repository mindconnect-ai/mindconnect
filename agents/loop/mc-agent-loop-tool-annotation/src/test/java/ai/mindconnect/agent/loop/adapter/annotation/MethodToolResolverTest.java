package ai.mindconnect.agent.loop.adapter.annotation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/** Annotated methods as tools: the schema their signature says, the call they are given, what they answer. */
class MethodToolResolverTest {

    enum Unit { CELSIUS, FAHRENHEIT }

    /** Package-private on purpose: a tool class need not be public. */
    static class Weather {
        @ToolMethod(name = "forecast", description = "The forecast for a city.")
        String forecast(@ToolParameter(name = "city", description = "The city") String city,
                        @ToolParameter(name = "days") int days,
                        @ToolParameter(name = "limit") long limit,
                        @ToolParameter(name = "threshold") double threshold,
                        @ToolParameter(name = "detailed") boolean detailed,
                        @ToolParameter(name = "unit") Unit unit,
                        @ToolParameter(name = "tag") List<String> tag,
                        @ToolParameter(name = "boxed") Integer boxed) {
            return city + " " + days + " " + limit + " " + threshold + " " + detailed + " " + unit + " " + tag + " " + boxed;
        }

        @ToolMethod(name = "greeting", description = "Greets.")
        private String greeting(@ToolParameter(name = "who") Optional<String> who, ToolCall call) {
            return "hello " + who.orElse("nobody") + " from " + call.callId();
        }

        @ToolMethod(name = "verdict", description = "Says how it went.")
        ToolOutput verdict(@ToolParameter(name = "fine") boolean fine) {
            return fine ? ToolOutput.ok("fine") : ToolOutput.failed("not fine");
        }

        @ToolMethod(name = "broken", description = "Always fails.")
        String broken() {
            throw new IllegalStateException("the sensor is down");
        }
    }

    private final MethodToolResolver resolver = MethodToolResolver.of(new Weather());

    private Tool tool(String name) {
        return resolver.resolve(name).orElseThrow();
    }

    private static ToolOutput call(Tool tool, Map<String, Object> arguments) {
        return tool.execute(new ToolCall("c1", tool.definition().name(), arguments));
    }

    @Test
    void every_annotated_method_is_a_tool_in_the_order_of_their_names() {
        assertThat(resolver.toolDefinitions()).extracting(ToolDefinition::name)
                .containsExactly("broken", "forecast", "greeting", "verdict");
        assertThat(resolver.resolve("nothing")).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void each_supported_type_has_its_schema_and_every_argument_but_an_optional_one_is_required() {
        Map<String, Object> schema = tool("forecast").definition().parametersSchema();
        Map<String, Map<String, Object>> property = (Map<String, Map<String, Object>>) schema.get("properties");

        assertThat(property.get("city")).containsEntry("type", "string").containsEntry("description", "The city");
        assertThat(property.get("days")).containsEntry("type", "integer");
        assertThat(property.get("limit")).containsEntry("type", "integer");
        assertThat(property.get("boxed")).containsEntry("type", "integer");
        assertThat(property.get("threshold")).containsEntry("type", "number");
        assertThat(property.get("detailed")).containsEntry("type", "boolean");
        assertThat(property.get("unit")).containsEntry("enum", List.of("CELSIUS", "FAHRENHEIT"));
        assertThat(property.get("tag")).containsEntry("type", "array");
        assertThat((Map<String, Object>) property.get("tag").get("items")).containsEntry("type", "string");
        assertThat((List<String>) schema.get("required"))
                .containsExactlyInAnyOrder("city", "days", "limit", "threshold", "detailed", "unit", "tag", "boxed");

        Map<String, Object> greeting = tool("greeting").definition().parametersSchema();
        assertThat((Map<String, Object>) greeting.get("properties")).containsOnlyKeys("who");
        assertThat(greeting.get("required")).satisfiesAnyOf(
                required -> assertThat(required).isNull(), required -> assertThat((List<?>) required).isEmpty());
    }

    @Test
    void numbers_are_converted_whatever_number_type_the_json_parser_chose() {
        ToolOutput output = call(tool("forecast"), Map.of("city", "Bonn", "days", 3L, "limit", 7, "threshold", 2,
                "detailed", true, "unit", "CELSIUS", "tag", List.of("rain"), "boxed", 4.0));

        assertThat(output).isEqualTo(ToolOutput.ok("Bonn 3 7 2.0 true CELSIUS [rain] 4"));
    }

    @Test
    void a_number_too_large_for_an_int_fails_instead_of_wrapping_around() {
        ToolOutput output = call(tool("forecast"), Map.of("city", "Bonn", "days", 5_000_000_000L, "limit", 7,
                "threshold", 2, "detailed", true, "unit", "CELSIUS", "tag", List.of(), "boxed", 1));

        assertThat(output).isInstanceOfSatisfying(ToolOutput.Completed.class, done -> assertThat(done.failed()).isTrue());
    }

    @Test
    void arguments_that_do_not_fit_the_schema_fail_before_the_method_runs() {
        assertThat(call(tool("forecast"), Map.of("city", "Bonn"))).isInstanceOfSatisfying(ToolOutput.Completed.class,
                done -> assertThat(done.failed()).isTrue());
        assertThat(((ToolOutput.Completed) call(tool("forecast"), Map.of("city", "Bonn"))).text()).contains("days");
    }

    @Test
    void an_optional_argument_may_be_left_out_and_a_tool_call_parameter_is_handed_the_call() {
        assertThat(call(tool("greeting"), Map.of())).isEqualTo(ToolOutput.ok("hello nobody from c1"));
        assertThat(call(tool("greeting"), Map.of("who", "Ada"))).isEqualTo(ToolOutput.ok("hello Ada from c1"));
    }

    @Test
    void a_tool_output_the_method_returns_is_taken_as_it_is() {
        assertThat(call(tool("verdict"), Map.of("fine", true))).isEqualTo(ToolOutput.ok("fine"));
        assertThat(call(tool("verdict"), Map.of("fine", false))).isEqualTo(ToolOutput.failed("not fine"));
    }

    @Test
    void what_the_method_throws_is_a_failed_output_with_its_message() {
        assertThat(call(tool("broken"), Map.of())).isEqualTo(ToolOutput.failed("the sensor is down"));
    }

    static class Nameless {
        @ToolMethod(name = "echo", description = "Echoes.")
        String echo(String text) {
            return text;
        }
    }

    static class Empty {
        String notATool() {
            return "";
        }
    }

    static class Twice {
        @ToolMethod(name = "same", description = "One.")
        String one() {
            return "1";
        }

        @ToolMethod(name = "same", description = "Two.")
        String two() {
            return "2";
        }
    }

    record Point(int x, int y) {
    }

    static class Nested {
        @ToolMethod(name = "plot", description = "Plots.")
        String plot(@ToolParameter(name = "point") Point point) {
            return "";
        }
    }

    static class Silent {
        @ToolMethod(name = "count", description = "Counts.")
        void count() {
        }
    }

    @Test
    void a_parameter_without_a_name_fails_when_the_resolver_is_made_naming_method_and_parameter() {
        assertThatThrownBy(() -> MethodToolResolver.of(new Nameless())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nameless.echo").hasMessageContaining("arg0")
                .hasMessageContaining("@ToolParameter");
    }

    @Test
    void an_object_without_a_tool_method_fails() {
        assertThatThrownBy(() -> MethodToolResolver.of(new Empty())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no method with @ToolMethod");
    }

    @Test
    void two_methods_with_one_tool_name_fail() {
        assertThatThrownBy(() -> MethodToolResolver.of(new Twice())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("two tools named same");
    }

    @Test
    void a_record_parameter_fails_naming_what_is_supported() {
        assertThatThrownBy(() -> MethodToolResolver.of(new Nested())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nested.plot").hasMessageContaining("point").hasMessageContaining("String, int");
    }

    @Test
    void a_void_method_fails_since_a_tool_returns_what_the_model_reads() {
        assertThatThrownBy(() -> MethodToolResolver.of(new Silent())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Silent.count").hasMessageContaining("returns void");
    }
}
