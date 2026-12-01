package ai.mindconnect.llm.adapter.composite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

class CompositeLlmConfigRepositoryTest {

    private final LlmConfig configured = config("openai", "gpt-6-luna");
    private final InMemoryLlmConfigRepository stored = InMemoryLlmConfigRepository.of();
    private final CompositeLlmConfigRepository repository = new CompositeLlmConfigRepository(stored,
            new ReadOnlyLlmConfigRepository(List.of(configured, LlmConfig.alias("agent-default", "stored-claude"))));

    @Test
    void a_config_only_the_read_only_source_has_is_found_by_name_and_by_id() {
        assertThat(repository.findByName("openai")).contains(configured);
        assertThat(repository.findById(configured.id())).contains(configured);
    }

    @Test
    void a_stored_config_of_the_same_name_wins() {
        LlmConfig changed = config("openai", "gpt-6-luna-mini");
        stored.save(changed);

        assertThat(repository.findByName("openai")).get().extracting(LlmConfig::model).isEqualTo("gpt-6-luna-mini");
        assertThat(repository.findById(configured.id())).as("the shadowed config is gone from view").isEmpty();
    }

    @Test
    void the_list_shows_both_sources_and_each_name_once() {
        stored.save(config("openai", "gpt-6-luna-mini"));
        stored.save(config("stored-claude", "claude-sonnet-4-6"));

        assertThat(repository.findAll()).extracting(LlmConfig::name)
                .containsExactlyInAnyOrder("openai", "stored-claude", "agent-default");
        assertThat(repository.findAll()).filteredOn(config -> config.name().equals("openai"))
                .singleElement().extracting(LlmConfig::model).isEqualTo("gpt-6-luna-mini");
    }

    @Test
    void an_alias_resolves_across_the_sources() {
        stored.save(config("stored-claude", "claude-sonnet-4-6"));
        stored.save(LlmConfig.alias("stored-alias", "openai"));

        assertThat(repository.findResolvedByName("agent-default")).get()
                .extracting(LlmConfig::model).isEqualTo("claude-sonnet-4-6");
        assertThat(repository.findResolvedByName("stored-alias")).contains(configured);
    }

    @Test
    void a_read_only_config_is_neither_changed_nor_deleted_and_the_store_stays_empty() {
        assertThatThrownBy(() -> repository.save(configured.withApiKey("${OTHER_KEY}")))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("'openai' is read-only");
        assertThatThrownBy(() -> repository.deleteById(configured.id()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("'openai' is read-only");
        assertThat(stored.findAll()).isEmpty();
    }

    @Test
    void a_new_config_is_saved_to_and_deleted_from_the_store() {
        LlmConfig mine = config("mine", "gpt-6-luna");
        repository.save(mine);
        assertThat(stored.findByName("mine")).isPresent();

        repository.deleteById(mine.id());
        assertThat(stored.findAll()).isEmpty();
    }

    @Test
    void the_plugin_combines_a_read_only_repository_of_the_registry_with_the_encrypted_store() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.provide(EncryptionHelper.class, () -> new EncryptionHelper("0123456789abcdef"));
            registry.provide(ReadOnlyLlmConfigRepository.class,
                    () -> new ReadOnlyLlmConfigRepository(List.of(configured)));
            registry.install(new LlmRepositoryPlugin());
            LlmConfigRepository configs = registry.get(LlmConfigRepository.class);

            assertThat(configs).isInstanceOf(CompositeLlmConfigRepository.class);
            assertThat(configs.findByName("openai")).contains(configured);
            configs.save(config("mine", "gpt-6-luna").withApiKey("not-a-real-key"));
            assertThat(configs.findByName("mine")).get().extracting(LlmConfig::apiKey).asString()
                    .startsWith(EncryptionHelper.ENC);
        }
    }

    @Test
    void without_a_read_only_repository_the_plugin_keeps_the_store_alone() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.install(new LlmRepositoryPlugin());

            assertThat(registry.get(LlmConfigRepository.class)).isNotInstanceOf(CompositeLlmConfigRepository.class);
        }
    }

    private static LlmConfig config(String name, String model) {
        return LlmConfig.builder().name(name).provider(StandardLlmModelProvider.OPENAI).model(model)
                .apiKey("${OPENAI_API_KEY}").build();
    }
}
