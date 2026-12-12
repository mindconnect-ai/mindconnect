package ai.mindconnect.jackson;

import ai.mindconnect.common.DomainException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MergePatchTest {

    record Settings(String model, Double temperature, Map<String, Object> extra) { }

    record Thing(String name, int rounds, Settings settings, List<String> tools, Map<String, Object> metadata,
                 Optional<String> group) {
        Thing {
            tools = List.copyOf(tools);
            metadata = Map.copyOf(metadata);
            if (name == null || name.isBlank()) throw new IllegalArgumentException("A thing needs a name");
        }
    }

    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();
    private final MergePatch patches = new MergePatch(JSON);
    private final Thing stored = new Thing("scout", 5, new Settings("small", 0.2, Map.of("seed", 7)),
            List.of("a", "b"), Map.of("memory", Map.of("enabled", true, "window", 20), "callable", false),
            Optional.of("research"));

    @Test
    void aNamedMemberIsSet_atEveryDepth_andTheOthersStay() {
        Thing patched = patches.apply(stored, json("""
                {"settings": {"model": "large"}, "metadata": {"memory": {"window": 40}}}"""), Thing.class);

        assertThat(patched.settings()).isEqualTo(new Settings("large", 0.2, Map.of("seed", 7)));
        assertThat(patched.metadata()).isEqualTo(Map.of("memory", Map.of("enabled", true, "window", 40),
                "callable", false));
        assertThat(patched.name()).isEqualTo("scout");
        assertThat(patched.tools()).containsExactly("a", "b");
        assertThat(patched.group()).contains("research");
    }

    @Test
    void nullRemovesAMember_aListOrMapThenEmpty_anOptionalEmpty() {
        Thing patched = patches.apply(stored, json("""
                {"settings": {"temperature": null}, "metadata": {"callable": null}, "tools": null, "group": null}"""),
                Thing.class);

        assertThat(patched.settings().temperature()).isNull();
        assertThat(patched.metadata()).containsOnlyKeys("memory");
        assertThat(patched.tools()).isEmpty();
        assertThat(patched.group()).isEmpty();
    }

    @Test
    void anArrayIsReplacedWhole() {
        assertThat(patches.apply(stored, json("{\"tools\": [\"c\"]}"), Thing.class).tools()).containsExactly("c");
    }

    @Test
    void anUnknownMemberIsRefused_atAnyDepth() {
        assertThatThrownBy(() -> patches.apply(stored, json("{\"nmae\": \"x\"}"), Thing.class))
                .isInstanceOf(DomainException.class).hasMessageContaining("nmae")
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo("INVALID"));
        assertThatThrownBy(() -> patches.apply(stored, json("{\"settings\": {\"modle\": \"x\"}}"), Thing.class))
                .isInstanceOf(DomainException.class).hasMessageContaining("modle");
    }

    @Test
    void aValueOfTheWrongType_orOneTheTypeRefuses_isRefused() {
        assertThatThrownBy(() -> patches.apply(stored, json("{\"rounds\": \"many\"}"), Thing.class))
                .isInstanceOf(DomainException.class).hasMessageContaining("Thing");
        assertThatThrownBy(() -> patches.apply(stored, json("{\"name\": \"\"}"), Thing.class))
                .isInstanceOf(DomainException.class).hasMessageContaining("A thing needs a name");
    }

    @Test
    void aWholeValueIsRead_withListsAndMapsLeftOutEmpty() {
        Thing read = patches.read(json("{\"name\": \"poet\", \"rounds\": 3, \"settings\": {\"model\": \"m\"}}"),
                Thing.class);

        assertThat(read.tools()).isEmpty();
        assertThat(read.metadata()).isEmpty();
        assertThat(read.group()).isEmpty();
        assertThat(read.settings().extra()).isEmpty();
    }

    @Test
    void theVersionOfAPatchIsItsExpectedVersion() {
        assertThat(MergePatch.version(json("{\"version\": 4}"))).isEqualTo(4L);
        assertThat(MergePatch.version(json("{}"))).isNull();
        assertThatThrownBy(() -> MergePatch.version(json("{\"version\": \"x\"}"))).isInstanceOf(DomainException.class);
    }

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
