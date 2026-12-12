package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.service.LlmConfigFormUiService;
import ai.mindconnect.agent.admin.ui.service.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.service.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.service.LlmModelCatalog;
import ai.mindconnect.agent.admin.ui.service.LlmPriceUiService;
import ai.mindconnect.agent.admin.ui.service.ModelListingProbe;
import ai.mindconnect.agent.api.service.LlmConfigTestService;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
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

    /** The model lists the form offers, asked over the application's HTTP client. */
    @Bean
    LlmModelCatalog llmModelCatalog(OkHttpClient httpClient, ObjectMapper objectMapper, SecretCipher encryption,
                                      ObjectProvider<EnvVarResolver> environment) {
        return new LlmModelCatalog(new LmStudioModelCatalog(httpClient, objectMapper),
                new ModelListingProbe(new ProviderModelCatalog(httpClient, objectMapper),
                        environment.getIfAvailable(EnvVarResolver::system), encryption));
    }

    @Bean
    LlmPriceUiService llmPriceUiService(LlmConfigService llmConfigService, LlmPriceService llmPriceService,
                                        ObjectProvider<EnvVarResolver> environment) {
        return new LlmPriceUiService(llmConfigService, llmPriceService, Clock.systemUTC(),
                environment.getIfAvailable(EnvVarResolver::system));
    }

    /** The configs the application's configuration states are found in the runtime's registry, if there is one. */
    @Bean
    LlmConfigUiService llmConfigUiService(LlmConfigService llmConfigService, LlmPriceUiService pricing,
                                          LlmModelCatalog llmModelCatalog, DefinitionAccess access,
                                          ObjectProvider<PluginRegistry> registry) {
        return new LlmConfigUiService(llmConfigService, pricing, llmModelCatalog, access,
                () -> registry.stream().findFirst().flatMap(found -> found.find(ReadOnlyLlmConfigRepository.class)));
    }

    @Bean
    LlmConfigFormUiService llmConfigFormUiService(LlmConfigService llmConfigService, SecretCipher encryption,
                                                  LlmModelCatalog llmModelCatalog) {
        return new LlmConfigFormUiService(llmConfigService, encryption, llmModelCatalog);
    }

    @Bean
    LlmConfigTestUiService llmConfigTestUiService(LlmConfigService llmConfigService,
                                                  LlmConfigTestService testService) {
        return new LlmConfigTestUiService(llmConfigService, testService);
    }
}
