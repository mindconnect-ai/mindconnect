package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmPriceUiService;
import ai.mindconnect.agent.api.service.LlmConfigTestService;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Makes the UI services of the LLM config screens — the configs, their form, their test, their prices; optional
 * beans are looked up at each use.
 */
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

    @Bean
    LlmPriceUiService llmPriceUiService(LlmConfigService llmConfigService, LlmPriceService llmPriceService,
                                        ObjectProvider<EnvVarResolver> environment) {
        return new LlmPriceUiService(llmConfigService, llmPriceService, Clock.systemUTC(),
                environment.getIfAvailable(EnvVarResolver::system));
    }

    @Bean
    LlmConfigUiService llmConfigUiService(LlmConfigService llmConfigService, LlmPriceUiService pricing,
                                          LmStudioModelCatalog lmStudioCatalog, ModelListingProbe providerListing,
                                          DefinitionAccess access, ObjectProvider<PluginRegistry> registry) {
        return new LlmConfigUiService(llmConfigService, pricing, lmStudioCatalog, providerListing, access,
                () -> registry.stream().findFirst().flatMap(found -> found.find(ReadOnlyLlmConfigRepository.class)));
    }

    @Bean
    LlmConfigFormUiService llmConfigFormUiService(LlmConfigService llmConfigService, SecretCipher encryption,
                                                  LmStudioModelCatalog lmStudioCatalog,
                                                  ModelListingProbe providerListing) {
        return new LlmConfigFormUiService(llmConfigService, encryption, lmStudioCatalog, providerListing);
    }

    @Bean
    LlmConfigTestUiService llmConfigTestUiService(LlmConfigService llmConfigService,
                                                  LlmConfigTestService testService) {
        return new LlmConfigTestUiService(llmConfigService, testService);
    }
}
