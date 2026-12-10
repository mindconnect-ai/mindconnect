package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.llm.gateway.app.pg.ApplicationDataSource;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.jackson.LlmJsonPlugin;
import ai.mindconnect.llm.management.adapter.file.plugin.FileLlmConfigPlugin;
import ai.mindconnect.llm.management.adapter.pg.plugin.PgLlmConfigPlugin;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

/**
 * The gateway as every host assembles it: the {@code llm-configs} plugin with the store plugins, which
 * pick themselves by {@code mindconnect.persistence.llm-configs.kind}, else
 * {@code mindconnect.persistence.kind} — {@code postgres} on the application's data source, {@code file}
 * or {@code memory} — and the {@code llm-gateway} plugin over our models. A plugin's setting is the
 * application's property of that name under {@code mindconnect}. The stores answer per request from the
 * namespace the {@link NamespaceFilter} binds. Any client may write a config here, so a {@code ${VAR}} in
 * one reads only the process variables {@code mindconnect.environment.allowed-variables} lists.
 */
@Configuration
class LlmGatewayConfiguration {

    @Bean
    BoundTenantScope scope() {
        return new BoundTenantScope();
    }

    @Bean(destroyMethod = "close")
    PluginRegistry llmRegistry(Environment environment, BoundTenantScope scope, ObjectProvider<DataSource> dataSource) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(environment.getProperty("mindconnect." + key)));
        registry.install(Plugin.of("application", into -> {
            into.provide(TenantScope.class, () -> scope);
            into.provide(LlmModelBundle.class, StandardLlmModelBundle::create);
            ApplicationDataSource.provide(into, dataSource);
        }));
        List.of(new JacksonPlugin(), new LlmJsonPlugin(), new LlmConfigPlugin(), new FileLlmConfigPlugin(),
                new PgLlmConfigPlugin(), new LlmGatewayPlugin()).forEach(registry::install);
        registry.start();
        return registry;
    }

    /** The registry's mapper is the application's: one mapper, which knows the LLM configs. */
    @Bean
    ObjectMapper objectMapper(PluginRegistry llmRegistry) {
        return llmRegistry.get(ObjectMapper.class);
    }

    @Bean
    LlmChatGateway llmChat(PluginRegistry llmRegistry) {
        return llmRegistry.get(LlmChatGateway.class);
    }

    @Bean
    LlmConfigService llmConfigService(PluginRegistry llmRegistry) {
        return llmRegistry.get(LlmConfigService.class);
    }

    @Bean
    LlmPriceService llmPriceService(PluginRegistry llmRegistry) {
        return llmRegistry.get(LlmPriceService.class);
    }

    @Bean
    OpenAPI openApi() {
        return new OpenAPI().info(new Info()
                .title("mindconnect LLM gateway")
                .description("Chat with a model by the name of its config, and manage configs and prices, per namespace.")
                .version("v1"));
    }
}
