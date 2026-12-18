package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SeedReaderTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule())
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private static InitialData entry(String name, String content) {
        return new InitialData(name, () -> new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    private final Map<String, List<InitialData>> folders = Map.of(
            "llm-configs/*.json", List.of(
                    entry("local.json", """
                            {"name": "local", "provider": "LM_STUDIO", "model": "qwen", "apiKey": "${LOCAL_KEY}"}"""),
                    entry("broken.json", "{ not json")),
            "agent-definitions/*.json", List.of(
                    entry("poet.json", """
                            {"name": "Poet", "description": "writes poems", "systemPrompt": "Write a poem.", "llmConfigName": "local"}""")),
            "skills/*.md", List.of(
                    entry("notes.md", """
                            ---
                            description: Use when taking notes
                            ---
                            Write the note down.
                            """),
                    entry("empty.md", "")));

    private final SeedReader reader = new SeedReader(mapper, pattern -> folders.getOrDefault(pattern, List.of()));

    @Test
    void each_kind_is_read_from_its_own_folder_and_an_unreadable_file_is_left_out() {
        assertThat(reader.llmConfigs()).extracting("name").containsExactly("local");
        assertThat(reader.agents()).extracting(agent -> agent.definition().name()).containsExactly("Poet");
        assertThat(reader.skills()).extracting("name").containsExactly("notes");
    }
}
