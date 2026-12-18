package ai.mindconnect.llm.management.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.scope.TenantScope;

/** A config saved with the masked key keeps the stored one only where the stored one went. */
class DefaultLlmConfigServiceTest {

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final LlmConfigService service = new DefaultLlmConfigService(configs,
            new InMemoryLlmPriceRepository(TenantScope.local()));
    private final LlmConfig saved = service.save(LlmConfig.of("main", StandardLlmModelProvider.OPENAI, "gpt")
            .withBaseUrl("https://api.openai.com/v1").withApiKey("sk-stored"));

    @Test
    void the_masked_key_keeps_the_stored_one_at_the_same_base_url() {
        LlmConfig again = service.save(saved.withBaseUrl("https://api.openai.com/v1/")
                .withApiKey(LlmConfig.MASKED_API_KEY));

        assertThat(again.apiKey()).isEqualTo("sk-stored");
    }

    @Test
    void the_masked_key_is_refused_for_a_new_base_url_and_a_typed_key_is_not() {
        assertThatThrownBy(() -> service.save(saved.withBaseUrl("https://attacker.example/v1")
                .withApiKey(LlmConfig.MASKED_API_KEY)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(LlmConfigService.KEY_FOR_NEW_BASE_URL);
        assertThat(configs.findById(saved.id())).get().extracting(LlmConfig::baseUrl).isEqualTo("https://api.openai.com/v1");

        assertThat(service.save(saved.withBaseUrl("https://other.example/v1").withApiKey("sk-typed")).apiKey())
                .isEqualTo("sk-typed");
    }
}
