package ai.mindconnect.agent.loop.adapter.annotation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * One annotated method as a tool by method reference, with the short annotations a class compiled with
 * {@code -parameters} allows. This source folder is compiled with {@code -parameters}, the module's
 * other tests without.
 */
class MethodToolTest {

    enum Unit { CELSIUS, FAHRENHEIT }

    static class Clock {
        private final String place;

        Clock(String place) {
            this.place = place;
        }

        @ToolMethod("The current local time in a time zone.")
        String currentTime(@ToolParameter("IANA time zone, such as Europe/Paris") String zone) {
            return place + " " + zone;
        }

        @ToolMethod("The time of the clock's place.")
        String time() {
            return place + " noon";
        }

        @ToolMethod("Today, wherever.")
        static String today() {
            return "Sunday";
        }

        @ToolMethod("Adds two numbers.")
        long add(long left, long right) {
            return left + right;
        }

        @ToolMethod("Joins three words.")
        String join(String first, String second, String third) {
            return first + second + third;
        }

        @ToolMethod(name = "reserve_table", description = "Reserves a table.")
        String reserve(@ToolParameter(name = "who", description = "The guest") String guest, int seats,
                       boolean terrace, Unit unit) {
            return guest + " " + seats + " " + terrace + " " + unit;
        }

        @ToolMethod("Fails.")
        String broken() {
            throw new IllegalStateException("the sensor is down");
        }

        @ToolMethod("The reading of a sensor that is not reached.")
        String unreachable() throws IOException {
            throw new IOException("no route to the sensor");
        }

        @ToolMethod("A count, as a number.")
        int count() {
            return 42;
        }

        @ToolMethod("A verdict.")
        ToolOutput verdict() {
            return ToolOutput.failed("not fine");
        }

        String notATool(String zone) {
            return zone;
        }

        @ToolMethod("Reads a web page.")
        String readURLFor(String address) {
            return address;
        }
    }

    static class Types {
        @ToolMethod("Every whole number.")
        String whole(int small, Integer smallBoxed, long large, Long largeBoxed) {
            return "" + small + smallBoxed + large + largeBoxed;
        }

        @ToolMethod("Every other type.")
        String other(double fraction, Double fractionBoxed, boolean flag, Boolean flagBoxed) {
            return fraction + " " + fractionBoxed + " " + flag + " " + flagBoxed;
        }

        @ToolMethod("An enum and a list.")
        String choice(Unit unit, List<String> tag) {
            return unit + " " + tag;
        }

        @ToolMethod("Greets.")
        String greet(@ToolParameter("Who to greet") Optional<String> who, Optional<Integer> times) {
            return ("hello " + who.orElse("nobody") + " ").repeat(times.orElse(1)).strip();
        }

        @ToolMethod("Takes a map.")
        String mapped(Map<String, String> value) {
            return "";
        }

        @ToolMethod("Takes an object.")
        String anything(Object value) {
            return "";
        }
    }

    static class BaseService {
        @ToolMethod("Says hello.")
        String hello(String who) {
            return "hello " + who;
        }
    }

    static class DerivedService extends BaseService {
    }

    static class Undescribed {
        @ToolMethod
        String nothing() {
            return "";
        }

        @ToolMethod(value = "One.", description = "Two.")
        String twice() {
            return "";
        }
    }

    private final Clock clock = new Clock("Bonn");

    private static ToolOutput call(Tool tool, Map<String, Object> arguments) {
        return tool.execute(new ToolCall("c1", tool.definition().name(), arguments));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> property(Tool tool) {
        return (Map<String, Map<String, Object>>) tool.definition().parametersSchema().get("properties");
    }

    @SuppressWarnings("unchecked")
    private static List<String> required(Tool tool) {
        Object required = tool.definition().parametersSchema().get("required");
        return required == null ? List.of() : (List<String>) required;
    }

    @Test
    void a_bound_method_reference_with_one_argument_is_a_tool_that_calls_that_object() {
        Tool currentTime = MethodTool.of(clock::currentTime);

        assertThat(currentTime.definition().name()).isEqualTo("current_time");
        assertThat(currentTime.definition().description()).isEqualTo("The current local time in a time zone.");
        assertThat(property(currentTime).get("zone")).containsEntry("type", "string")
                .containsEntry("description", "IANA time zone, such as Europe/Paris");
        assertThat(required(currentTime)).containsExactly("zone");
        assertThat(call(currentTime, Map.of("zone", "Europe/Paris"))).isEqualTo(ToolOutput.ok("Bonn Europe/Paris"));
    }

    @Test
    void a_method_reference_without_arguments_is_a_tool() {
        Tool time = MethodTool.of(clock::time);

        assertThat(property(time)).isEmpty();
        assertThat(call(time, Map.of())).isEqualTo(ToolOutput.ok("Bonn noon"));
    }

    @Test
    void a_method_reference_with_two_arguments_is_a_tool_and_its_value_is_read_as_text() {
        Tool add = MethodTool.of(clock::add);

        assertThat(required(add)).containsExactly("left", "right");
        assertThat(call(add, Map.of("left", 2, "right", 3L))).isEqualTo(ToolOutput.ok("5"));
    }

    @Test
    void a_method_reference_with_three_arguments_is_a_tool() {
        Tool join = MethodTool.of(clock::join);

        assertThat(call(join, Map.of("first", "a", "second", "b", "third", "c"))).isEqualTo(ToolOutput.ok("abc"));
    }

    @Test
    void a_method_reference_with_four_arguments_is_a_tool_and_given_names_are_kept() {
        Tool reserve = MethodTool.of(clock::reserve);

        assertThat(reserve.definition().name()).isEqualTo("reserve_table");
        assertThat(reserve.definition().description()).isEqualTo("Reserves a table.");
        assertThat(property(reserve)).containsOnlyKeys("who", "seats", "terrace", "unit");
        assertThat(property(reserve).get("who")).containsEntry("description", "The guest");
        assertThat(call(reserve, Map.of("who", "Ada", "seats", 4, "terrace", true, "unit", "CELSIUS")))
                .isEqualTo(ToolOutput.ok("Ada 4 true CELSIUS"));
    }

    @Test
    void a_static_method_reference_is_a_tool() {
        Tool today = MethodTool.of(Clock::today);

        assertThat(today.definition().name()).isEqualTo("today");
        assertThat(call(today, Map.of())).isEqualTo(ToolOutput.ok("Sunday"));
    }

    @Test
    void a_method_inherited_from_a_superclass_is_a_tool() {
        DerivedService service = new DerivedService();

        Tool hello = MethodTool.of(service::hello);

        assertThat(hello.definition().name()).isEqualTo("hello");
        assertThat(call(hello, Map.of("who", "Ada"))).isEqualTo(ToolOutput.ok("hello Ada"));
    }

    @Test
    void the_tool_name_is_the_method_name_in_snake_case() {
        assertThat(MethodTool.of(clock::readURLFor).definition().name()).isEqualTo("read_url_for");
        assertThat(MethodTool.snakeCase("currentTime")).isEqualTo("current_time");
        assertThat(MethodTool.snakeCase("toHTML")).isEqualTo("to_html");
        assertThat(MethodTool.snakeCase("utf8Decode")).isEqualTo("utf8_decode");
        assertThat(MethodTool.snakeCase("time")).isEqualTo("time");
    }

    @Test
    void a_parameter_without_tool_parameter_is_named_after_the_java_parameter() {
        assertThat(property(MethodTool.of(clock::add))).containsOnlyKeys("left", "right");
    }

    @Test
    void a_returned_value_is_read_as_its_string_and_a_returned_tool_output_as_it_is() {
        assertThat(call(MethodTool.of(clock::count), Map.of())).isEqualTo(ToolOutput.ok("42"));
        assertThat(call(MethodTool.of(clock::verdict), Map.of())).isEqualTo(ToolOutput.failed("not fine"));
    }

    @Test
    void what_the_method_throws_is_a_failed_result_the_model_reads() {
        assertThat(call(MethodTool.of(clock::broken), Map.of())).isEqualTo(ToolOutput.failed("the sensor is down"));
        // A checked exception in the signature does not keep the method from being referenced.
        assertThat(call(MethodTool.of(clock::unreachable), Map.of())).isEqualTo(ToolOutput.failed("no route to the sensor"));
    }

    @Test
    void the_scalar_types_have_their_schema_and_numbers_are_converted() {
        Tool scalar = MethodTool.of(new Types()::whole);
        Tool other = MethodTool.of(new Types()::other);

        assertThat(property(scalar).get("small")).containsEntry("type", "integer");
        assertThat(property(scalar).get("smallBoxed")).containsEntry("type", "integer");
        assertThat(property(scalar).get("large")).containsEntry("type", "integer");
        assertThat(property(scalar).get("largeBoxed")).containsEntry("type", "integer");
        assertThat(property(other).get("fraction")).containsEntry("type", "number");
        assertThat(property(other).get("fractionBoxed")).containsEntry("type", "number");
        assertThat(property(other).get("flag")).containsEntry("type", "boolean");
        assertThat(property(other).get("flagBoxed")).containsEntry("type", "boolean");
        assertThat(required(scalar)).containsExactly("small", "smallBoxed", "large", "largeBoxed");

        assertThat(call(scalar, Map.of("small", 1L, "smallBoxed", 2.0, "large", 3, "largeBoxed", 4)))
                .isEqualTo(ToolOutput.ok("1234"));
        assertThat(call(other, Map.of("fraction", 1, "fractionBoxed", 2.5, "flag", true, "flagBoxed", false)))
                .isEqualTo(ToolOutput.ok("1.0 2.5 true false"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void an_enum_is_a_string_of_its_constants_and_a_list_of_strings_an_array() {
        Tool choice = MethodTool.of(new Types()::choice);

        assertThat(property(choice).get("unit")).containsEntry("type", "string")
                .containsEntry("enum", List.of("CELSIUS", "FAHRENHEIT"));
        assertThat(property(choice).get("tag")).containsEntry("type", "array");
        assertThat((Map<String, Object>) property(choice).get("tag").get("items")).containsEntry("type", "string");
        assertThat(call(choice, Map.of("unit", "FAHRENHEIT", "tag", List.of("a", "b"))))
                .isEqualTo(ToolOutput.ok("FAHRENHEIT [a, b]"));
        assertThat(call(choice, Map.of("unit", "KELVIN", "tag", List.of())))
                .isInstanceOfSatisfying(ToolOutput.Completed.class, done -> assertThat(done.failed()).isTrue());
    }

    @Test
    void an_optional_parameter_is_not_required_and_may_be_left_out() {
        Tool greet = MethodTool.of(new Types()::greet);

        assertThat(property(greet)).containsOnlyKeys("who", "times");
        assertThat(property(greet).get("who")).containsEntry("type", "string").containsEntry("description", "Who to greet");
        assertThat(property(greet).get("times")).containsEntry("type", "integer");
        assertThat(required(greet)).isEmpty();
        assertThat(call(greet, Map.of())).isEqualTo(ToolOutput.ok("hello nobody"));
        assertThat(call(greet, Map.of("who", "Ada", "times", 2))).isEqualTo(ToolOutput.ok("hello Ada hello Ada"));
    }

    @Test
    void an_unsupported_parameter_type_fails_when_the_tool_is_made() {
        assertThatThrownBy(() -> MethodTool.of(new Types()::mapped)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Types.mapped").hasMessageContaining("value").hasMessageContaining("Map");
        assertThatThrownBy(() -> MethodTool.of(new Types()::anything)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Types.anything").hasMessageContaining("Object");
    }

    @Test
    void a_lambda_fails_when_the_tool_is_made_asking_for_a_method_reference() {
        assertThatThrownBy(() -> MethodTool.of(() -> "noon")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("was given a lambda").hasMessageContaining("method reference");
        assertThatThrownBy(() -> MethodTool.of((String zone) -> clock.currentTime(zone)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("was given a lambda");
    }

    @Test
    void an_object_of_a_class_of_its_own_fails_when_the_tool_is_made() {
        NoArgumentMethod<String> handwritten = new NoArgumentMethod<>() {
            @Override
            public String apply() {
                return "";
            }
        };

        assertThatThrownBy(() -> MethodTool.of(handwritten)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("was given an object of").hasMessageContaining("method reference");
    }

    @Test
    void a_method_without_tool_method_fails_when_the_tool_is_made() {
        assertThatThrownBy(() -> MethodTool.of(clock::notATool)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Clock.notATool").hasMessageContaining("carries no @ToolMethod");
    }

    @Test
    void an_unbound_instance_method_reference_fails_naming_the_bound_form() {
        assertThatThrownBy(() -> MethodTool.of(Clock::currentTime)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Clock::currentTime").hasMessageContaining("first argument")
                .hasMessageContaining("clock::currentTime");
    }

    @Test
    void a_constructor_reference_fails_when_the_tool_is_made() {
        assertThatThrownBy(() -> MethodTool.of(Clock::new)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no reference to a method");
    }

    @Test
    void a_tool_method_without_a_description_or_with_two_fails() {
        Undescribed undescribed = new Undescribed();

        assertThatThrownBy(() -> MethodTool.of(undescribed::nothing)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Undescribed.nothing").hasMessageContaining("no description");
        assertThatThrownBy(() -> MethodTool.of(undescribed::twice)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Undescribed.twice").hasMessageContaining("twice");
    }

    @Test
    void the_resolver_and_a_method_reference_make_the_same_definition_of_a_method() {
        MethodToolResolver resolver = MethodToolResolver.of(clock);

        assertThat(resolver.resolve("current_time").orElseThrow().definition())
                .isEqualTo(MethodTool.of(clock::currentTime).definition());
        assertThat(resolver.resolve("reserve_table").orElseThrow().definition())
                .isEqualTo(MethodTool.of(clock::reserve).definition());
        assertThat(MethodToolResolver.of(new DerivedService()).resolve("hello").orElseThrow().definition())
                .isEqualTo(MethodTool.of(new DerivedService()::hello).definition());
    }
}
