package ai.mindconnect.agent.cli.local;

import java.time.Duration;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import okhttp3.OkHttpClient;

import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigId;
import ai.mindconnect.llm.management.api.domain.LlmConfigType;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;

/**
 * An LLM gateway that knows one OpenAI model, set up from an API key. The
 * model is registered under its own name, so that is the name settings and
 * agents use for it.
 */
final class OpenAiChat {

    private static final int MAX_OUTPUT_TOKENS = 16_000;

    private final String apiKey;
    private final String model;
    private final JsonMapperFactory json;

    OpenAiChat(String apiKey, String model, JsonMapperFactory json) {
        this.apiKey = apiKey;
        this.model = model;
        this.json = json;
    }

    LlmChatGateway chat() {
        InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(LlmScopeSupplier.local());
        configs.save(new LlmConfig(LlmConfigId.random(), model, StandardLlmModelProvider.OPENAI, model, null, apiKey, 0.0,
                MAX_OUTPUT_TOKENS, Map.of(), null, false, null, null, null, LlmConfigType.CHAT, null));
        // No read timeout: a reasoning model sends its first byte after it has thought.
        OkHttpClient http = new OkHttpClient.Builder()
                .readTimeout(Duration.ZERO).callTimeout(Duration.ofMinutes(10)).build();
        ObjectMapper json = this.json.create().registerModule(new JavaTimeModule());
        return new DefaultLlmChatGateway(configs, Map.of(
                StandardLlmModelProvider.OPENAI.providerId(), new OpenAiResponsesChatModel(http, json)),
                new LlmConfigResolver(EnvVarResolver.system(), EncryptionHelper.noEncryption()));
    }
}
