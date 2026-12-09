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
import ai.mindconnect.llm.gateway.LlmGatewayPlugin;
import ai.mindconnect.plugin.Setting;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * The gateway as the harness wires it, with configs and prices per namespace
 * in Postgres ({@code PgLlmRepositoryConfiguration}), or in memory with
 * {@code mindconnect.llm.persistence=memory} ({@link LlmPersistence}). A
 * {@code ${VAR}} in a config resolves in the process environment, but only for the
 * names {@code mindconnect.environment.allowed-variables} lists — any client may
 * write a config here, and must not read the server's other variables through it.
 * Keys are stored as given, which is why the seeded configs carry placeholders only.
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
    LlmStandardModelBundle llmModelBundle(ObjectMapper json) {
        return LlmStandardModelBundle.create(json);
    }

    @Bean
    LlmChatGateway llmChat(LlmConfigRepository llmConfigRepository, LlmStandardModelBundle llmModelBundle,
                           Environment environment) {
        LlmConfigResolver resolver = new LlmConfigResolver(allowedVariables(environment), EncryptionHelper.noEncryption());
        return new DefaultLlmChatGateway(llmConfigRepository, llmModelBundle.chatModel(), resolver);
    }

    /** The process variables a config's {@code ${VAR}} may read, as the Admin UI reads the same setting. */
    static EnvVarResolver allowedVariables(Environment environment) {
        Setting<List<String>> setting = LlmGatewayPlugin.ALLOWED_VARIABLES;
        String listed = environment.getProperty("mindconnect." + setting.key());
        return LlmGatewayPlugin.processVariables(listed == null ? setting.defaultValue() : setting.parser().apply(listed));
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("mindconnect LLM gateway")
                .description("Chat with a model by the name of its config, and manage configs and prices, per namespace.")
                .version("v1"));
    }
}
