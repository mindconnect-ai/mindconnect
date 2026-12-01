package ai.mindconnect.agent.starter.session.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The keys an IDE completes under {@code mindconnect.} are the keys the starter reads: the plugins'
 * settings, which it reads as {@code mindconnect.<setting key>} (the list {@link InstalledPluginsTest}
 * holds), and the few it reads itself; a key of an earlier release is described as deprecated, naming
 * the key that replaces it.
 */
class ConfigurationMetadataTest {

    /** What the starter reads itself, beside the plugins' settings. */
    private static final List<String> READ_BY_THE_STARTER = List.of(
            LlmConfigPropertyReader.PREFIX, LlmConfigPropertyReader.DEFAULT_CONFIG,
            "mindconnect.agent.stateless.llm-config-name", "mindconnect.sessions.delete-directory",
            "mindconnect.task-queue.node-id", "mindconnect.task-queue.lease",
            "mindconnect.task-queue.retention", "mindconnect.task-queue.maintenance-interval");

    /** The keys of earlier releases that are still read, each with the key that replaces it. */
    private static final List<String> FORMER = List.of(
            "mindconnect.agent.task-queue.run-workers", "mindconnect.task-queue.store",
            "mindconnect.file-store.backend", "mindconnect.vector-store.backend");

    @Test
    void every_key_described_is_read_and_every_setting_of_the_plugins_is_described() throws IOException {
        List<String> described = new ArrayList<>();
        List<String> deprecated = new ArrayList<>();
        JsonNode metadata;
        try (InputStream in = resource("/META-INF/additional-spring-configuration-metadata.json")) {
            metadata = new ObjectMapper().readTree(in);
        }
        metadata.get("properties").forEach(property -> {
            assertThat(property.path("type").asText()).as(property.toString()).isNotBlank();
            assertThat(property.path("description").asText()).as(property.toString()).isNotBlank();
            if (property.has("deprecation")) {
                assertThat(property.path("deprecation").path("replacement").asText()).as(property.toString())
                        .isNotBlank();
                deprecated.add(property.get("name").asText());
            } else {
                described.add(property.get("name").asText());
            }
        });
        List<String> settings = pluginSettings().stream().map(key -> "mindconnect." + key).toList();

        assertThat(described).contains(LlmConfigPropertyReader.PREFIX, LlmConfigPropertyReader.DEFAULT_CONFIG,
                "mindconnect.persistence", "mindconnect.data.base-dir", "mindconnect.agent.tools.unruled",
                "mindconnect.task-queue.run-workers", "mindconnect.task-queue.persistence").doesNotHaveDuplicates();
        assertThat(deprecated).containsExactlyInAnyOrderElementsOf(FORMER);
        assertThat(described).allMatch(key -> settings.contains(key) || READ_BY_THE_STARTER.contains(key));
        assertThat(described).containsAll(settings);
    }

    /** The settings the installed plugins declare, as {@link InstalledPluginsTest} expects them. */
    private static List<String> pluginSettings() throws IOException {
        try (InputStream in = resource("/installed-plugins/memory.txt")) {
            String listed = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String settings = listed.substring(listed.indexOf("== settings") + "== settings".length());
            return Arrays.stream(settings.split("\n")).map(String::strip)
                    .takeWhile(line -> !line.startsWith("=="))
                    .filter(line -> !line.isEmpty()).toList();
        }
    }

    private static InputStream resource(String name) {
        return ConfigurationMetadataTest.class.getResourceAsStream(name);
    }
}
