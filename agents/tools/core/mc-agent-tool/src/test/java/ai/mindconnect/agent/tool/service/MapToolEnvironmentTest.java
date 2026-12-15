package ai.mindconnect.agent.tool.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.plugin.setting.Setting;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MapToolEnvironmentTest {

    private static final Setting<String> KEY = Setting.text("tools.key", "a key").defaultsTo("fallback");

    @Test
    void a_service_is_found_by_its_type_or_as_an_instance_then_by_the_lookup() {
        AtomicReference<Object> late = new AtomicReference<>();
        MapToolEnvironment environment = MapToolEnvironment.builder()
                .service(CharSequence.class, "text")
                .services(type -> Optional.ofNullable(late.get()))
                .build();

        assertThat(environment.find(CharSequence.class)).contains("text");
        assertThat(environment.find(Comparable.class)).contains("text");
        assertThat(environment.find(Integer.class)).isEmpty();

        late.set(42);
        assertThat(environment.find(Integer.class)).as("asked at call time").contains(42);
        late.set("not a number");
        assertThat(environment.find(Integer.class)).as("an answer of another type is none").isEmpty();
    }

    @Test
    void a_blank_string_is_not_set_in_the_map_and_in_the_lookup() {
        Map<String, String> more = new HashMap<>(Map.of("late", " ", "other", "value"));
        MapToolEnvironment environment = MapToolEnvironment.builder()
                .string("blank", "  ")
                .string("missing", null)
                .string("set", "x")
                .strings(key -> Optional.ofNullable(more.get(key)))
                .build();

        assertThat(environment.findString("blank")).isEmpty();
        assertThat(environment.findString("missing")).isEmpty();
        assertThat(environment.findString("set")).contains("x");
        assertThat(environment.findString("late")).isEmpty();
        assertThat(environment.findString("other")).contains("value");
        more.put("other", "changed");
        assertThat(environment.findString("other")).contains("changed");
    }

    @Test
    void a_setting_is_read_from_its_string_without_a_source() {
        assertThat(MapToolEnvironment.builder().string("tools.key", "set").build().getSetting(KEY)).isEqualTo("set");
        assertThat(MapToolEnvironment.builder().string("tools.key", " ").build().getSetting(KEY)).isEqualTo("fallback");
    }

    @Test
    void a_setting_is_read_from_the_source_and_blank_means_its_default() {
        Map<String, Object> values = new HashMap<>();
        MapToolEnvironment environment = MapToolEnvironment.builder()
                .string("tools.key", "ignored")
                .settings(setting -> values.get(setting.key()))
                .build();

        assertThat(environment.getSetting(KEY)).isEqualTo("fallback");
        values.put("tools.key", "");
        assertThat(environment.getSetting(KEY)).isEqualTo("fallback");
        values.put("tools.key", "from source");
        assertThat(environment.getSetting(KEY)).isEqualTo("from source");
    }
}
