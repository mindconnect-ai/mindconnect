package ai.mindconnect.agent.admin.config;

import ai.mindconnect.agent.registry.adapter.workflow.WorkflowRegistryInstaller;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.jackson.JacksonWorkflowSerializer;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/** The admin UI's own infrastructure: its HTTP client, its JSON settings, the credentials key, the registry's workflow installer. */
@Configuration
public class InfrastructureConfig {

    /**
     * Shared client for SSE-streamed LLM calls; read timeout is zero so a
     * long-running chat completion isn't aborted mid-token.
     */
    @Bean
    OkHttpClient okHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)  // no timeout for SSE streams
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    /** How this application writes JSON; the runtime builds the mapper, Spring's ObjectMapper is that one. */
    @Bean
    JsonMapperCustomizer jsonMapperCustomizer() {
        return mapper -> mapper
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /**
     * The key stored LLM credentials are encrypted with. Required, with no default
     * on purpose: a hard-coded fallback would be a publicly known key.
     */
    @Bean
    SecretCipher secretCipher(
            @Value("${mindconnect.encryption.secret-key:}") String secretKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException(
                "mindconnect.encryption.secret-key is not set. It encrypts stored LLM "
                + "credentials, so there is no default. Set it via the "
                + "MINDCONNECT_ENCRYPTION_SECRET_KEY environment variable (use a strong, "
                + "private 32-character value).");
        }
        return new SecretCipher(secretKey);
    }

    /**
     * The registry's workflow installer, wired here because this app is the host that
     * has both a registry and a workflow store; the installer module knows no Spring. Its store reads
     * only what the caller may read, as the screens' does.
     */
    @Bean
    WorkflowRegistryInstaller workflowRegistryInstaller(PluginRegistry registry, JsonMapperFactory json) {
        return new WorkflowRegistryInstaller(ReadCheckedWorkflowRepository.of(registry),
                new JacksonWorkflowSerializer(WorkflowObjectMapperFactory.create(json)), json);
    }
}
