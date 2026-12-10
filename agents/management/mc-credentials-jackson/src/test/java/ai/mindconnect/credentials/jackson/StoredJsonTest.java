package ai.mindconnect.credentials.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.credentials.domain.ApiKeyCreds;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.FormCreds;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        registry.install(new CredentialsJsonPlugin());
        registry.start();
        return registry.get(ObjectMapper.class);
    }

    @Test
    void a_connection_with_oauth2_credentials_keeps_its_stored_form() throws IOException {
        assertStoredForm("connection-oauth2", connection("google", new OAuth2UserCreds("access-1", "refresh-1",
                UPDATED, List.of("mail.read", "mail.send"), Map.of("email", "david@example.com"))));
    }

    @Test
    void a_connection_with_an_api_key_keeps_its_stored_form() throws IOException {
        assertStoredForm("connection-apikey", connection("openai", new ApiKeyCreds("enc:sk-123")));
    }

    @Test
    void a_connection_with_form_credentials_keeps_its_stored_form() throws IOException {
        Map<String, String> secrets = new LinkedHashMap<>();
        secrets.put("password", "enc:pw");
        secrets.put("pin", "enc:1234");
        assertStoredForm("connection-form", connection("imap", new FormCreds(secrets)));
    }

    private static Connection connection(String provider, UserCredentials credentials) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("host", "imap.example.com");
        settings.put("user", "david");
        return new Connection(ConnectionId.of("conn-" + provider), UserId.of("david"), provider, "arbeit", "Arbeit",
                ConnectionState.CONNECTED, null, credentials, settings, true, CREATED, UPDATED);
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
