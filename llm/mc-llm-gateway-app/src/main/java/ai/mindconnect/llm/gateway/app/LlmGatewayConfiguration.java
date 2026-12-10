package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The gateway as the harness wires it, with configs and prices per namespace
 * in Postgres ({@code PgLlmRepositoryConfiguration}), or in memory with
 * {@code mindconnect.llm.persistence=memory} ({@link LlmPersistence}). A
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
    @Conditional(LlmPersistence.InMemory.class)
    LlmConfigRepository memoryLlmConfigRepository(LlmScopeSupplier scope) {
        return new InMemoryLlmConfigRepository(scope);
    }

    @Bean
    @Conditional(LlmPersistence.InMemory.class)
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

    /** Closed with the context, so okhttp's threads do not outlive it. */
    @Bean(destroyMethod = "close")
    StandardLlmModelBundle llmModelBundle(ObjectMapper json) {
        return StandardLlmModelBundle.create(json);
    }

    @Bean
    LlmChatGateway llmChat(LlmConfigRepository llmConfigRepository, StandardLlmModelBundle llmModelBundle) {
        LlmConfigResolver resolver = new LlmConfigResolver(EnvVarResolver.system(), SecretCipher.noEncryption());
        return new DefaultLlmChatGateway(llmConfigRepository, llmModelBundle.chatModel(), resolver);
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("mindconnect LLM gateway")
                .description("Chat with a model by the name of its config, and manage configs and prices, per namespace.")
                .version("v1"));
    }
}
