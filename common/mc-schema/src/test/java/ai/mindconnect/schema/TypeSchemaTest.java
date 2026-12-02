package ai.mindconnect.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class TypeSchemaTest {

    enum Mood { CALM, STORMY }

    record Item(String name, int count) { }

    record Forecast(String city, double temperature, boolean dry, Mood mood, List<String> hints,
                    List<Item> items, Optional<String> note, long day) { }

    static final class Ticket {
        private String title;
        private int priority;
        private Optional<String> owner;

        Ticket() {
        }
    }

    record Node(String name, List<Node> children) { }

    @Test
    void a_record_is_an_object_of_its_components_each_required_but_an_optional_one() {
        Schema schema = TypeSchema.of(Forecast.class).schema();

        assertThat(schema.getType()).isEqualTo(Schema.Type.OBJECT);
        assertThat(schema.getProperties()).containsOnlyKeys("city", "temperature", "dry", "mood", "hints", "items",
                "note", "day");
        assertThat(schema.getRequired()).containsExactly("city", "temperature", "dry", "mood", "hints", "items", "day");
        assertThat(schema.getProperties().get("temperature").getType()).isEqualTo(Schema.Type.NUMBER);
        assertThat(schema.getProperties().get("day").getType()).isEqualTo(Schema.Type.INTEGER);
        assertThat(schema.getProperties().get("mood").getEnumValues()).containsExactly("CALM", "STORMY");
        assertThat(schema.getProperties().get("items").getItems().getProperties()).containsOnlyKeys("name", "count");
        assertThat(schema.toMap()).containsEntry("additionalProperties", false);
    }

    @Test
    void the_value_of_a_record_is_read_back_from_what_its_schema_describes() {
        Forecast forecast = TypeSchema.of(Forecast.class).valueOf(Map.of(
                "city", "Bremen", "temperature", 12, "dry", false, "mood", "STORMY",
                "hints", List.of("umbrella"), "items", List.of(Map.of("name", "coat", "count", 2L)),
                "day", 3));

        assertThat(forecast).isEqualTo(new Forecast("Bremen", 12.0, false, Mood.STORMY, List.of("umbrella"),
                List.of(new Item("coat", 2)), Optional.empty(), 3L));
    }

    @Test
    void a_simple_class_is_read_through_its_fields() {
        Schema schema = TypeSchema.of(Ticket.class).schema();
        Ticket ticket = TypeSchema.of(Ticket.class).valueOf(Map.of("title", "Fix it", "priority", 1, "owner", "ada"));

        assertThat(schema.getRequired()).containsExactly("title", "priority");
        assertThat(ticket.title).isEqualTo("Fix it");
        assertThat(ticket.priority).isEqualTo(1);
        assertThat(ticket.owner).contains("ada");
    }

    @Test
    void a_value_that_does_not_fit_the_schema_is_refused_with_everything_wrong_with_it() {
        assertThatThrownBy(() -> TypeSchema.of(Item.class).valueOf(Map.of("count", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing required field 'name'")
                .hasMessageContaining("'count' must be an integer");
    }

    @Test
    void a_number_that_does_not_fit_an_int_fails_instead_of_wrapping_around() {
        assertThatThrownBy(() -> TypeSchema.of(Item.class).valueOf(Map.of("name", "a", "count", 3_000_000_000L)))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void a_type_a_schema_cannot_describe_is_refused_with_its_place() {
        record WithMap(Map<String, String> labels) { }

        assertThatThrownBy(() -> TypeSchema.of(WithMap.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("labels");
        assertThatThrownBy(() -> TypeSchema.of(Node.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("refers to itself");
    }

    @Test
    void scalars_stand_for_themselves() {
        assertThat(TypeSchema.of(String.class).valueOf("x")).isEqualTo("x");
        assertThat(TypeSchema.of(Integer.class).valueOf(4L)).isEqualTo(4);
        assertThat(TypeSchema.of(Mood.class).valueOf("CALM")).isEqualTo(Mood.CALM);
    }
}
