package ai.mindconnect.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

class JsonMapperFactoryTest {

    private static final ContributedModule.Word HELLO = new ContributedModule.Word("hello");

    private final JsonMapperFactory factory = new JsonMapperFactory(List.of(new ContributedModule()));

    @Test
    void every_mapper_has_the_modules_it_was_given() throws Exception {
        assertThat(factory.create().writeValueAsString(HELLO)).isEqualTo("\"hello\"");
        assertThat(factory.builder().build().writeValueAsString(HELLO)).isEqualTo("\"hello\"");
        assertThat(factory.create(new JsonFactory()).writeValueAsString(HELLO)).isEqualTo("\"hello\"");
    }

    @Test
    void nothing_but_the_modules_and_unknown_properties_is_set() {
        ObjectMapper plain = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        ObjectMapper made = factory.create();

        assertThat(made.getSerializationConfig().getSerializationFeatures())
                .isEqualTo(plain.getSerializationConfig().getSerializationFeatures());
        assertThat(made.getDeserializationConfig().getDeserializationFeatures())
                .isEqualTo(plain.getDeserializationConfig().getDeserializationFeatures());
    }

    record Named(String name) { }

    @Test
    void every_mapper_ignores_unknown_properties() throws Exception {
        String json = "{\"name\":\"a\",\"later\":1}";

        assertThat(factory.create().readValue(json, Named.class)).isEqualTo(new Named("a"));
        assertThat(factory.builder().build().readValue(json, Named.class)).isEqualTo(new Named("a"));
        assertThat(factory.create(new JsonFactory()).readValue(json, Named.class)).isEqualTo(new Named("a"));
    }

    @Test
    void every_mapper_has_the_convention() {
        assertThat(factory.create().getRegisteredModuleIds()).contains(ConventionJsonModule.class.getName());
        assertThat(factory.builder().build().getRegisteredModuleIds()).contains(ConventionJsonModule.class.getName());
        assertThat(factory.create(new JsonFactory()).getRegisteredModuleIds())
                .contains(ConventionJsonModule.class.getName());
    }

    @Test
    void what_a_caller_sets_on_the_builder_is_kept() throws Exception {
        ObjectMapper indenting = factory.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

        assertThat(indenting.writeValueAsString(Map.of("a", HELLO))).isEqualTo("{\n  \"a\" : \"hello\"\n}");
    }
}
