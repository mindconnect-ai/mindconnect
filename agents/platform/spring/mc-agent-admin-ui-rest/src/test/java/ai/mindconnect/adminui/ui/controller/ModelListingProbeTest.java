package ai.mindconnect.adminui.ui.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import okhttp3.OkHttpClient;

/** The config form's model list never carries a server secret to a base URL the form chose. */
class ModelListingProbeTest {

    private static final String SAVED_URL = "https://api.openai.com/v1";
    private static final String ATTACKER = "https://attacker.example/v1";

    private final List<LlmConfig> asked = new ArrayList<>();
    private final ProviderModelCatalog catalog = new ProviderModelCatalog(new OkHttpClient(), new ObjectMapper()) {
        @Override
        public ModelListing<Model> fetch(LlmConfig config) {
            asked.add(config);
            return new ModelListing<>(config.baseUrl(), List.of(), null);
        }
    };
    private final EncryptionHelper encryption = new EncryptionHelper("0123456789abcdef");
    private final ModelListingProbe probe = new ModelListingProbe(catalog,
            EnvVarResolver.of(Map.of("SECRET", "server-secret")), encryption);
    private final LlmConfig saved = LlmConfig.of("main", StandardLlmModelProvider.OPENAI, "gpt")
            .withBaseUrl(SAVED_URL).withApiKey(encryption.encryptTagged("stored-key"));

    @Test
    void the_saved_key_is_not_sent_to_a_new_base_url() {
        ModelListing<ProviderModelCatalog.Model> listing = probe.submitted(StandardLlmModelProvider.OPENAI, ATTACKER,
                LlmConfigForm.MASKED_KEY, saved);

        assertThat(asked).isEmpty();
        assertThat(listing.error()).isEqualTo(ModelListingProbe.STORED_KEY_ELSEWHERE);
    }

    @Test
    void the_saved_key_goes_to_its_own_base_url_decrypted() {
        probe.submitted(StandardLlmModelProvider.OPENAI, SAVED_URL, LlmConfigForm.MASKED_KEY, saved);

        assertThat(asked).singleElement().satisfies(config -> {
            assertThat(config.baseUrl()).isEqualTo(SAVED_URL);
            assertThat(config.apiKey()).isEqualTo("stored-key");
        });
    }

    @Test
    void a_placeholder_or_an_encrypted_value_in_the_request_is_never_resolved() {
        ModelListing<ProviderModelCatalog.Model> variable = probe.submitted(StandardLlmModelProvider.OPENAI, ATTACKER,
                "${SECRET}", null);
        ModelListing<ProviderModelCatalog.Model> copied = probe.submitted(StandardLlmModelProvider.OPENAI, ATTACKER,
                saved.apiKey(), null);

        assertThat(asked).isEmpty();
        assertThat(variable.error()).isEqualTo(ModelListingProbe.NOT_RESOLVED);
        assertThat(copied.error()).isEqualTo(ModelListingProbe.NOT_RESOLVED);
    }

    @Test
    void a_key_typed_in_the_form_is_sent_as_typed() {
        probe.submitted(StandardLlmModelProvider.OPENAI, ATTACKER, "typed-key", null);

        assertThat(asked).singleElement().extracting(LlmConfig::apiKey).isEqualTo("typed-key");
    }
}
