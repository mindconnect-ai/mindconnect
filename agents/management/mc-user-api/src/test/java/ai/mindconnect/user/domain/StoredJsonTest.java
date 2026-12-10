package ai.mindconnect.user.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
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
        registry.start();
        return registry.get(ObjectMapper.class);
    }

    @Test
    void a_user_tool_keeps_its_stored_form_with_the_computed_additional() throws IOException {
        assertStoredForm("user-tool", new UserTool(UserToolId.of("ut-1"), UserId.of("david"),
                AgentId.of("mail-agent"), "read_mail", "read_work_mail", "Reads the work mailbox",
                Map.of("account", "arbeit"), true, true,
                Map.of("read_mail", new UserTool.Member(false, true)), CREATED, UPDATED));
    }

    @Test
    void preferences_keep_their_stored_form_without_empty() throws IOException {
        assertStoredForm("preferences", new Preferences(UserId.of("david"), "office.email",
                Map.of("mailbox", "work", "folder", "INBOX"), UPDATED));
    }

    @Test
    void a_notification_keeps_its_stored_form() throws IOException {
        assertStoredForm("notification", new Notification(NotificationId.of("n-1"), UserId.of("david"),
                "setup.variable.MC_EMAIL_HOST", NotificationLevel.ACTION_REQUIRED, "Set up your mailbox",
                "The mail tools need a host.", "Set it up", "/profile/variables", CREATED, UPDATED, null));
    }

    @Test
    void an_api_token_keeps_its_stored_form() throws IOException {
        assertStoredForm("api-token", new ApiToken(ApiTokenId.of("tok-1"), UserId.of("david"), "laptop",
                "sha256:0123abcd", "mc_…abcd", CREATED, null, UPDATED));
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
