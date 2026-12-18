package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class JsonTextTest {

    @Test
    void parsed_json_is_written_back_with_its_strings_escaped() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("text", "say \"hi\"\n\tback\\slash\u0001");
        value.put("numbers", List.of(1, 2.5, 3L));
        value.put("flags", Arrays.asList(true, null));
        value.put("nested", Map.of("empty", List.of()));

        assertThat(JsonText.of(value)).isEqualTo("{\"text\":\"say \\\"hi\\\"\\n\\tback\\\\slash\\u0001\","
                + "\"numbers\":[1,2.5,3],\"flags\":[true,null],\"nested\":{\"empty\":[]}}");
    }
}
