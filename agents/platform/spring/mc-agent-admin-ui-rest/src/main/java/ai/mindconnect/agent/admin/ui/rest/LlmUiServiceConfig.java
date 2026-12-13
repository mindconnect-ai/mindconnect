package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Admin UI LLM configs: makes the model catalogs the configs screen and its form ask. */
@Configuration
public class LlmUiServiceConfig {

    @Bean
    LmStudioModelCatalog lmStudioModelCatalog(OkHttpClient httpClient, ObjectMapper objectMapper) {
        return new LmStudioModelCatalog(httpClient, objectMapper);
    }

    @Bean
    ModelListingProbe modelListingProbe(OkHttpClient httpClient, ObjectMapper objectMapper, SecretCipher encryption,
                                        ObjectProvider<EnvVarResolver> environment) {
        return new ModelListingProbe(new ProviderModelCatalog(httpClient, objectMapper),
                new LlmConfigResolver(environment.getIfAvailable(EnvVarResolver::system), encryption));
    }
}
