package ai.mindconnect.agent.management.skill.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Documents as the stores hold them today read back equal and are written in the very same shape. */
class StoredJsonTest {

    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant UPDATED = Instant.parse("2026-01-03T04:05:06.789Z");

    private final ObjectMapper json = runtimeMapper();

    /** The mapper of a runtime: the one every store of an installation writes with. */
    private static ObjectMapper runtimeMapper() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new JacksonPlugin());
        registry.install(new IdJsonPlugin());
        registry.start();
        return registry.get(ObjectMapper.class);
    }

    @Test
    void a_skill_keeps_its_stored_form() throws IOException {
        assertStoredForm("skill", new Skill(SkillId.of("skill-1"), "summarise-mail", "Summarises a thread",
                "office", "Read the thread and summarise it.", List.of("read_mail", "search_mail"), true,
                SkillSource.MANAGED, null, CREATED, UPDATED, 3L));
    }

    /**
     * Reads the stored document, compares it with what it stands for, and writes it again: the
     * same text, so no field is renamed, added, lost or moved.
     */
    private void assertStoredForm(String name, Object expected) throws IOException {
        String stored;
        try (InputStream in = getClass().getResourceAsStream("/stored/" + name + ".json")) {
            stored = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
        Object read = json.readValue(stored, expected.getClass());
        assertThat(read).isEqualTo(expected);
        assertThat(json.writeValueAsString(read)).isEqualTo(stored);
    }
}
