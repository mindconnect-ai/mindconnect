package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.api.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;
import ai.mindconnect.llm.gateway.service.DefaultLlmGatewayRegistry;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.gateway.service.RoutingLlmChatService;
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
    LlmPriceService llmPriceService(LlmPriceRepository prices, LlmConfigRepository configs) {
        return new LlmPriceService(prices, configs);
    }

    @Bean
    LlmConfigService llmConfigService(LlmConfigRepository configs, LlmPriceService prices) {
        return new LlmConfigService(configs, prices);
    }

    /** Our standard providers, as the harness's LLM plugin takes them. */
    @Bean
    LlmChatService llmChat(LlmConfigRepository configs, ObjectMapper json) {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        LlmConfigResolver resolver = new LlmConfigResolver(EnvVarResolver.system(), EncryptionHelper.noEncryption());
        return new RoutingLlmChatService(configs,
                new DefaultLlmGatewayRegistry(new LlmStandardProviders(http, json).chatGateway()), resolver);
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("mindconnect LLM gateway")
                .description("Chat with a model by the name of its config, and manage configs and prices, per namespace.")
                .version("v1"));
    }
}
