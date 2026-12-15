package ai.mindconnect.agent.api.app;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;

import com.fasterxml.jackson.databind.SerializationFeature;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.TimeUnit;

/**
 * The agent server. The agent runtime comes from {@code mc-agent-starter-session};
 * what is left here is the server's own.
 */
@SpringBootApplication
public class AgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }

    /** The server's own HTTP client, for the SSE streams it consumes — no read timeout. */
    @Bean
    OkHttpClient okHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)  // no timeout for SSE streams
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    /**
     * This server writes its JSON indented; the runtime builds the mapper, dates as ISO text, and Spring's
     * ObjectMapper is that one.
     */
    @Bean
    JsonMapperCustomizer jsonMapperCustomizer() {
        return mapper -> mapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    /**
     * The encryption key as a bean, for the Spring beans that ask for one (the MCP starter's). The runtime
     * reads the same property itself; this bean makes a server start without it fail at once.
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
}
