package ai.mindconnect.agent.tool.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRepository;

/** Users add only what reads, unless the namespace's admins say otherwise per tool. */
class UserToolPolicyTest {

    @Test
    void by_default_users_add_tools_that_read_and_none_that_write() {
        UserToolPolicy policy = UserToolPolicy.of(Optional::empty);

        assertThat(policy.allows("web_search")).isTrue();
        assertThat(policy.allows("vector_search")).isTrue();
        assertThat(policy.allows("vector_upsert")).as("would poison the namespace's knowledge").isFalse();
        assertThat(policy.allows("vector_delete_file")).isFalse();
        assertThat(policy.allows("vector_ingest_file")).isFalse();
        assertThat(policy.allows("bash")).isFalse();
        assertThat(policy.allows("mail_send")).isFalse();
    }

    @Test
    void the_namespaces_tool_settings_allow_and_forbid() {
        Map<String, ToolSettings> stored = new HashMap<>();
        stored.put("mail_send", ToolSettings.none().withUsersMayAdd(true));
        stored.put("web_search", ToolSettings.none().withUsersMayAdd(false));
        ToolRepository repository = new ToolRepository() {
            @Override
            public ToolSettings getSettings(String toolName) {
                return stored.getOrDefault(toolName, ToolSettings.none());
            }

            @Override
            public Map<String, ToolSettings> getAllSettings() {
                return stored;
            }

            @Override
            public void save(String toolName, ToolSettings settings) {
                stored.put(toolName, settings);
            }

            @Override
            public void delete(String toolName) {
                stored.remove(toolName);
            }

            @Override
            public long getVersion() {
                return 0;
            }
        };
        UserToolPolicy policy = UserToolPolicy.of(() -> Optional.of(repository));

        assertThat(policy.allows("mail_send")).isTrue();
        assertThat(policy.allows("web_search")).isFalse();
        assertThat(policy.allows("web_read")).isTrue();
    }
}
