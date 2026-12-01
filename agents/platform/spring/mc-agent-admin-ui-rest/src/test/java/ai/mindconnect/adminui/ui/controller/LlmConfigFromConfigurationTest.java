package ai.mindconnect.adminui.ui.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.composite.CompositeLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import okhttp3.OkHttpClient;

/**
 * A config the application's configuration states is listed and shown marked as such, without Edit
 * and Delete, its key masked, and its edit form is its read-only detail; a stored config is unchanged.
 */
class LlmConfigFromConfigurationTest {

    private final LlmConfig configured = LlmConfig.builder().name("luna").provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-6-luna").apiKey("${OPENAI_API_KEY}").build();
    private final LlmConfig stored = LlmConfig.builder().name("claude").provider(StandardLlmModelProvider.ANTHROPIC)
            .model("claude-sonnet-4-6").apiKey("${ANTHROPIC_API_KEY}").build();
    private final ReadOnlyLlmConfigRepository given = new ReadOnlyLlmConfigRepository(List.of(configured));
    private final CompositeLlmConfigRepository configs =
            new CompositeLlmConfigRepository(InMemoryLlmConfigRepository.of(stored), given);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final ObjectMapper json = new ObjectMapper();
    private final LlmConfigUiController controller;

    LlmConfigFromConfigurationTest() {
        registry.provide(ReadOnlyLlmConfigRepository.class, () -> given);
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("pluginRegistry", registry);
        controller = new LlmConfigUiController(configs, new LlmConfigService(configs, null),
                EncryptionHelper.noEncryption(), beans.getBeanProvider(EnvVarResolver.class), new OkHttpClient(), json,
                beans.getBeanProvider(PluginRegistry.class));
    }

    @AfterEach
    void close() {
        registry.close();
    }

    @Test
    void the_list_marks_the_config_of_the_configuration_and_offers_no_delete_for_it() throws Exception {
        String list = json.writeValueAsString(controller.list());

        assertThat(list).contains("OPENAI · gpt-6-luna · from the application's configuration (read-only)");
        assertThat(list).contains("\"url\":\"/admin/api/llm-configs/" + stored.id().value() + "\",\"method\":\"DELETE\"")
                .doesNotContain("\"url\":\"/admin/api/llm-configs/" + configured.id().value() + "\",\"method\":\"DELETE\"");
        assertThat(count(list, "\"id\":\"delete\"")).as("one Delete, the stored config's").isEqualTo(1);
    }

    @Test
    void the_detail_of_the_config_of_the_configuration_is_read_only_and_masks_the_key() throws Exception {
        String detail = json.writeValueAsString(controller.detail(configured.id().value()).getBody());

        assertThat(detail).contains("from the application's configuration (read-only)", "••••••••")
                .doesNotContain("${OPENAI_API_KEY}", "\"id\":\"edit\"", "\"id\":\"delete\"").contains("\"id\":\"test\"");
        assertThat(json.writeValueAsString(controller.editForm(configured.id().value()).getBody()))
                .as("the edit form is the read-only detail").isEqualTo(detail);
    }

    @Test
    void a_stored_config_keeps_edit_and_delete() throws Exception {
        String detail = json.writeValueAsString(controller.detail(stored.id().value()).getBody());

        assertThat(detail).contains("\"id\":\"edit\"", "\"id\":\"delete\"").doesNotContain("application's configuration");
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }
}
