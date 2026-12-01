package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import okhttp3.OkHttpClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * The gateway as the harness wires it, with configs and prices per namespace
 * in Postgres ({@code PgLlmStoreConfiguration}), or in memory with
 * {@code mindconnect.llm.store=memory}. A
 * {@code ${VAR}} in a config resolves in the process environment; keys are
 * stored as given, which is why the seeded configs carry placeholders only.
 */
@Configuration
class LlmGatewayConfiguration {

    @Bean
    ThreadBoundLlmScopeSupplier scope() {
        return new ThreadBoundLlmScopeSupplier();
    }

    @Bean
    Module llmJsonModule() {
        return new LlmJsonModule();
    }

    @Bean
    @ConditionalOnProperty(name = "mindconnect.llm.store", havingValue = "memory")
    LlmConfigRepository memoryLlmConfigRepository(LlmScopeSupplier scope) {
        return new InMemoryLlmConfigRepository(scope);
    }

    @Bean
    @ConditionalOnProperty(name = "mindconnect.llm.store", havingValue = "memory")
    LlmPriceRepository memoryLlmPriceRepository(LlmScopeSupplier scope) {
        return new InMemoryLlmPriceRepository(scope);
    }

    @Bean
    LlmPriceService llmPriceService(LlmPriceRepository llmPriceRepository, LlmConfigRepository llmConfigRepository) {
        return new LlmPriceService(llmPriceRepository, llmConfigRepository);
    }

    @Bean
    LlmConfigService llmConfigService(LlmConfigRepository llmConfigRepository, LlmPriceService llmPriceService) {
        return new LlmConfigService(llmConfigRepository, llmPriceService);
    }

    /** Our standard chat models, as the harness's LLM plugin takes them. */
    @Bean
    LlmChatGateway llmChat(LlmConfigRepository llmConfigRepository, ObjectMapper json) {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        LlmConfigResolver resolver = new LlmConfigResolver(EnvVarResolver.system(), EncryptionHelper.noEncryption());
        return new DefaultLlmChatGateway(llmConfigRepository, new LlmStandardModelBundle(http, json).chatModel(), resolver);
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("mindconnect LLM gateway")
                .description("Chat with a model by the name of its config, and manage configs and prices, per namespace.")
                .version("v1"));
    }
}
