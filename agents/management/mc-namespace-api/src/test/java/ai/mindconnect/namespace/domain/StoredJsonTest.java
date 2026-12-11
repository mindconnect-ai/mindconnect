package ai.mindconnect.namespace.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void a_namespace_keeps_its_stored_form() throws IOException {
        assertStoredForm("namespace", new NamespaceDefinition(new Namespace("team-a"), "Team A",
                Email.of("david@example.com"), CREATED, Set.of(Email.of("david@example.com")),
                Set.of(Email.of("anna@example.com")), Map.of("API_KEY", "enc:abc123"), new Namespace("brand-x"),
                Map.of("support", Set.of(Email.of("anna@example.com"))),
                List.of(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")),
                        AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("group:support")),
                        AccessGrant.of(AccessGrant.Kind.WORKFLOW, "payroll", Set.of("group:support")))));
    }

    /** A record written before namespaces had groups and grants reads with none: every definition open. */
    @Test
    void a_namespace_stored_before_groups_and_grants_reads_with_none() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/stored/namespace-before-groups.json")) {
            NamespaceDefinition read = json.readValue(in, NamespaceDefinition.class);

            assertThat(read.groups()).isEmpty();
            assertThat(read.grants()).isEmpty();
            assertThat(read.users()).containsExactly(Email.of("anna@example.com"));
        }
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
