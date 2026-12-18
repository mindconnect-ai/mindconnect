package ai.mindconnect.jackson;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.common.JsonByWireName;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import org.junit.jupiter.api.Test;

class ConventionJsonModuleTest {

    /** An id as the APIs write them: one value, checked, made by {@code of}. */
    public record ItemId(String value) {
        public ItemId {
            if (value == null || value.isBlank()) throw new IllegalArgumentException("An item id must not be blank");
        }

        public static ItemId of(String value) {
            return new ItemId(value);
        }
    }

    /** One String, but no {@code of}: an ordinary record. */
    public record Note(String text) { }

    /** Names its JSON itself. */
    public record Code(String value) {
        public static Code of(String value) {
            return new Code(value);
        }

        @JsonValue
        public String shouted() {
            return value.toUpperCase();
        }
    }

    @JsonByWireName
    public enum Colour {
        LIGHT_BLUE("light-blue"), RED("red");

        private final String wireName;

        Colour(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        public static Colour fromWire(String text) {
            for (Colour colour : values()) {
                if (colour.wireName.equals(text)) return colour;
            }
            throw new IllegalArgumentException("Unknown colour '" + text + "'");
        }
    }

    /** The same two methods, but not marked: stored by its name. */
    public enum Size {
        EXTRA_LARGE("extra-large");

        private final String wireName;

        Size(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        public static Size fromWire(String text) {
            for (Size size : values()) {
                if (size.wireName.equals(text)) return size;
            }
            throw new IllegalArgumentException("Unknown size '" + text + "'");
        }
    }

    record Item(ItemId id, Colour colour, Note note, Map<ItemId, Colour> related) { }

    private final ObjectMapper json = new JsonMapperFactory(List.of()).create();

    @Test
    void an_id_is_its_value_and_an_enum_its_wire_name() throws Exception {
        Item item = new Item(ItemId.of("i-1"), Colour.LIGHT_BLUE, new Note("hi"), Map.of(ItemId.of("i-2"), Colour.RED));

        String written = json.writeValueAsString(item);

        assertThat(written).isEqualTo(
                "{\"id\":\"i-1\",\"colour\":\"light-blue\",\"note\":{\"text\":\"hi\"},\"related\":{\"i-2\":\"red\"}}");
        assertThat(json.readValue(written, Item.class)).isEqualTo(item);
    }

    @Test
    void an_enum_with_wire_name_methods_but_without_the_mark_is_its_name() throws Exception {
        assertThat(json.writeValueAsString(Size.EXTRA_LARGE)).isEqualTo("\"EXTRA_LARGE\"");
        assertThat(json.writeValueAsString(Map.of(Size.EXTRA_LARGE, 1))).isEqualTo("{\"EXTRA_LARGE\":1}");
        assertThat(json.readValue("\"EXTRA_LARGE\"", Size.class)).isEqualTo(Size.EXTRA_LARGE);
    }

    /** A record whose component may be empty: once nullable, now an {@code Optional}. */
    record Child(ItemId id, Optional<ItemId> parentId) { }

    /** The same record as it was written while the component was nullable. */
    record NullableChild(ItemId id, ItemId parentId) { }

    @Test
    void an_optional_is_stored_as_the_nullable_value_it_replaces() throws Exception {
        for (NullableChild stored : List.of(new NullableChild(ItemId.of("c"), ItemId.of("p")),
                new NullableChild(ItemId.of("c"), null))) {
            String storedJson = json.writeValueAsString(stored);
            Child read = json.readValue(storedJson, Child.class);

            assertThat(read).isEqualTo(new Child(stored.id(), Optional.ofNullable(stored.parentId())));
            assertThat(json.writeValueAsString(read)).isEqualTo(storedJson);
        }
        assertThat(json.readValue("{\"id\":\"c\"}", Child.class)).isEqualTo(new Child(ItemId.of("c"), Optional.empty()));
    }

    @Test
    void an_enum_is_a_map_key_by_its_wire_name() throws Exception {
        Map<Colour, ItemId> byColour = Map.of(Colour.LIGHT_BLUE, ItemId.of("i-1"));

        String written = json.writeValueAsString(byColour);

        assertThat(written).isEqualTo("{\"light-blue\":\"i-1\"}");
        assertThat(json.readValue(written, new TypeReference<Map<Colour, ItemId>>() { })).isEqualTo(byColour);
    }

    @Test
    void a_value_the_factory_refuses_fails_as_a_creator_that_throws() {
        assertThatThrownBy(() -> json.readValue("\" \"", ItemId.class))
                .isInstanceOf(ValueInstantiationException.class)
                .hasMessageContaining("An item id must not be blank");
        assertThatThrownBy(() -> json.readValue("\"green\"", Colour.class))
                .isInstanceOf(ValueInstantiationException.class)
                .hasMessageContaining("Unknown colour 'green'");
    }

    @Test
    void null_stays_null() throws Exception {
        assertThat(json.readValue("{\"id\":null,\"colour\":null}", Item.class)).isEqualTo(new Item(null, null, null, null));
    }

    @Test
    void a_type_that_names_its_json_value_keeps_its_own_way() throws Exception {
        assertThat(json.writeValueAsString(Code.of("abc"))).isEqualTo("\"ABC\"");
    }

    @Test
    void an_explicit_registration_wins() throws Exception {
        SimpleModule explicit = new SimpleModule("explicit-for-tests");
        explicit.addSerializer(ItemId.class, new StdSerializer<>(ItemId.class) {
            @Override
            public void serialize(ItemId id, JsonGenerator out, SerializerProvider provider) throws IOException {
                out.writeString("explicit:" + id.value());
            }
        });

        ObjectMapper withExplicit = new JsonMapperFactory(List.of(explicit)).create();

        assertThat(withExplicit.writeValueAsString(ItemId.of("i-1"))).isEqualTo("\"explicit:i-1\"");
    }
}
