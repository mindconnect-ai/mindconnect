package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.demo.adapter.openaisdk.OpenAiSdkChatModel;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;

import java.util.List;
import java.util.Map;

/**
 * A chat through the {@link LlmChatGateway}, with a chat model of one's own
 * behind it: the SDK-based {@link OpenAiSdkChatModel} takes the place of our OpenAI
 * chat model, and the caller notices nothing. The configs live in an
 * {@link LlmConfigRepository} in memory; the caller names a config, nothing else.
 *
 * <p>The key comes from {@code mc.env} or the environment; the first argument is the question. Every
 * run is a paid call to OpenAI.
 */
public final class LlmChatWithOwnChatModelDemo {

    private LlmChatWithOwnChatModelDemo() {
    }

    public static void main(String[] args) {
        // The configs of one namespace. The key stays a placeholder in the store and
        // resolves on every call, here from mc.env.
        LlmConfigRepository llmConfigRepository = new InMemoryLlmConfigRepository(LlmScopeSupplier.fixed("demo"));
        llmConfigRepository.save(LlmConfig.builder()
                .name("openai-mini")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey("${OPENAI_API_KEY}")
                .build());
        llmConfigRepository.save(LlmConfig.alias("agent-default", "openai-mini"));

        LlmChatGateway chat = new DefaultLlmChatGateway(llmConfigRepository,
                Map.of(StandardLlmModelProviderId.OPENAI.id(), new OpenAiSdkChatModel()),
                config -> LlmConfigResolver.resolved(config, DemoConsole.environment()));

        chat.chatStreaming(LlmChatGatewayRequest.of("agent-default", List.of(
                LlmMessage.system("Answer in one short paragraph."),
                LlmMessage.user(DemoConsole.question(args)))), DemoConsole::print);
    }
}
