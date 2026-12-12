package ai.mindconnect.namespace.access.check;

import static org.assertj.core.api.Assertions.assertThat;


import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;

/**
 * An LLM config renamed or deleted through the service made on the checked store is told to the access guard,
 * so that the grants on its name go with it.
 */
class AccessCheckedLlmConfigRepositoryTest {

    private final RecordingAccessGuard guard = new RecordingAccessGuard();
    private final LlmConfigService configs = new DefaultLlmConfigService(new AccessCheckedLlmConfigRepository(
            new InMemoryLlmConfigRepository(TenantScope.local()), guard, guard),
            new InMemoryLlmPriceRepository(TenantScope.local()));

    @Test
    void a_new_config_is_no_rename_a_changed_name_is_a_delete_is_told_and_each_write_is_audited() {
        LlmConfig saved = configs.save(LlmConfig.of("opus", StandardLlmModelProvider.ANTHROPIC, "claude-opus-5")
                .withApiKey("key"));
        LlmConfig changed = configs.save(saved.withApiKey("other"));
        LlmConfig renamed = configs.save(changed.withName("opus-5"));

        assertThat(configs.delete(renamed.id())).isTrue();
        assertThat(configs.delete(LlmConfigId.of("gone"))).isFalse();

        assertThat(guard.told).containsExactly(
                "renamed LlmConfig[name=opus] to LlmConfig[name=opus-5]",
                "deleted LlmConfig[name=opus-5]");
        assertThat(guard.audited).containsExactly("opus created", "opus changed", "opus-5 renamed from opus",
                "opus-5 deleted");
    }
}
