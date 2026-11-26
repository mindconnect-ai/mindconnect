package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;

import java.util.List;

/**
 * A chat through the gateway's {@code LlmChat}, assembled by {@link LlmRuntime}'s builder
 * with our providers behind it: the configs live in memory, and the caller names a
 * config, nothing else. Which
 * provider, model and key that means is the store's business; here an alias
 * {@code agent-default} points at an OpenAI config, so the model behind the name can
 * change without the caller noticing.
 *
 * <p>The key comes from {@code mc.env} or the environment; the first argument is the question. Every
 * run is a paid call to OpenAI.
 */
public final class LlmChatWithOurProvidersDemo {

    private LlmChatWithOurProvidersDemo() {
    }

    public static void main(String[] args) {
        // Our providers, one per provider family, with an HTTP client of their own that the runtime
        // closes; the configs live in memory. The key stays a placeholder in the store and resolves
        // on every call, here from mc.env.
        LlmStandardProviders providers = LlmStandardProviders.create();
        LlmRequest request = LlmRequest.streaming("agent-default", List.of(
                LlmMessage.system("Answer in one short paragraph."),
                LlmMessage.user(DemoConsole.question(args))));
        try (LlmRuntime llm = LlmRuntime.builder()
                .providers(providers.chat())
                .owns(providers)
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", "${OPENAI_API_KEY}"),
                        LlmConfig.alias("agent-default", "openai-mini")))
                .secrets(config -> LlmConfigResolver.resolved(config, DemoConsole.environment()))
                .build()) {
            llm.chat().chatStreaming(request, DemoConsole::print);
        }
    }
}
