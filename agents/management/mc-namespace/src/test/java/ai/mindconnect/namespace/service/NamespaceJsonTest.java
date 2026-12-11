package ai.mindconnect.namespace.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A grant of a kind or action a newer version brought is left out on reading and written back on saving. */
class NamespaceJsonTest {

    private static final String KNOWN = "{\"kind\":\"AGENT\",\"name\":\"helpdesk\",\"grantees\":[\"group:support\"],\"action\":\"USE\"}";
    private static final String NEW_KIND = "{\"kind\":\"SOMETHING_NEW\",\"name\":\"gpt-*\",\"grantees\":[\"group:support\"],\"action\":\"USE\",\"extra\":1}";
    private static final String NEW_ACTION = "{\"kind\":\"TOOL\",\"name\":\"search\",\"grantees\":[\"user:anna@example.com\"],\"action\":\"SOMETHING_NEW\"}";

    private final ObjectMapper mapper = runtimeMapper();
    private final NamespaceJson converter = new NamespaceJson(mapper);

    private static ObjectMapper runtimeMapper() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new JacksonPlugin());
        registry.install(new IdJsonPlugin());
        registry.start();
        return registry.get(ObjectMapper.class);
    }

    private JsonNode stored(String... grants) throws Exception {
        return mapper.readTree("{\"id\":\"team-a\",\"createdBy\":\"david@example.com\",\"createdAt\":\"2026-01-02T03:04:05Z\","
                + "\"groups\":{\"support\":[\"anna@example.com\"]},\"grants\":[" + String.join(",", grants) + "]}");
    }

    @Test
    void a_record_with_grants_of_a_kind_and_an_action_this_version_does_not_know_reads_with_the_known_ones() throws Exception {
        NamespaceDefinition read = converter.read(stored(KNOWN, NEW_KIND, NEW_ACTION));

        assertThat(read.grants()).containsExactly(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")));
        assertThat(read.grantsOn(AccessGrant.Kind.AGENT, "helpdesk")).hasSize(1);
        assertThat(read.grantsOn(AccessGrant.Kind.TOOL, "search")).isEmpty();
    }

    @Test
    void saving_writes_the_grants_this_version_does_not_know_back_as_they_were() throws Exception {
        JsonNode stored = stored(KNOWN, NEW_KIND, NEW_ACTION);
        NamespaceDefinition changed = converter.read(stored)
                .withGrant(AccessGrant.of(AccessGrant.Kind.SKILL, "letters", Set.of("group:support")))
                .withoutGrants(AccessGrant.Kind.AGENT, "helpdesk");

        JsonNode written = converter.write(changed, Optional.of(stored));

        assertThat(written.get("grants")).containsExactly(
                mapper.readTree("{\"kind\":\"SKILL\",\"name\":\"letters\",\"grantees\":[\"group:support\"],\"action\":\"USE\"}"),
                mapper.readTree(NEW_KIND), mapper.readTree(NEW_ACTION));
        assertThat(converter.read(written).grants()).extracting(AccessGrant::name).containsExactly("letters");
    }

    @Test
    void a_record_with_only_known_grants_is_written_as_the_mapper_writes_it() throws Exception {
        NamespaceDefinition namespace = new NamespaceDefinition(new Namespace("team-a"), "Team A",
                Email.of("david@example.com"), Instant.parse("2026-01-02T03:04:05Z"), Set.of(),
                Set.of(Email.of("anna@example.com")), Map.of("API_KEY", "enc:abc123"), new Namespace("brand-x"),
                Map.of("support", Set.of(Email.of("anna@example.com"))),
                List.of(new AccessGrant(AccessGrant.Kind.TOOL, "search", Set.of("group:support"), AccessAction.READ)));

        JsonNode written = converter.write(namespace, Optional.of(mapper.valueToTree(namespace)));

        assertThat(mapper.writeValueAsString(written)).isEqualTo(mapper.writeValueAsString(namespace));
        assertThat(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(written))
                .isEqualTo(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(namespace));
        assertThat(converter.read(written)).isEqualTo(namespace);
    }

    @Test
    void a_grant_this_version_does_not_know_is_reported_once_however_often_it_is_read() throws Exception {
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            converter.read(stored(KNOWN, NEW_KIND));
            converter.read(stored(KNOWN, NEW_KIND));
        } finally {
            System.setErr(err);
        }

        String log = captured.toString(StandardCharsets.UTF_8);
        assertThat(log).contains("'team-a'", "SOMETHING_NEW", "gpt-*");
        assertThat(log.split("SOMETHING_NEW", -1)).hasSize(2);
    }

    @Test
    void a_grant_it_cannot_read_for_another_reason_still_fails_the_read() throws Exception {
        assertThatThrownBy(() -> converter.read(stored("{\"kind\":\"AGENT\",\"name\":\"helpdesk\",\"grantees\":[\"nobody\"]}")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
