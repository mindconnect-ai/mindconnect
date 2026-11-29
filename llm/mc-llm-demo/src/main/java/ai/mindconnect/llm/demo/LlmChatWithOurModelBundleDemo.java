package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;

import java.util.List;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;

/**
 * A chat through the gateway's {@code LlmChatGateway}, assembled by {@link LlmGatewayBundle}'s builder
 * with our models behind it: the configs live in memory, and the caller names a
 * config, nothing else. Which
 * provider, model and key that means is the store's business; here an alias
 * {@code agent-default} points at an OpenAI config, so the model behind the name can
 * change without the caller noticing.
 *
 * <p>The key comes from {@code mc.env} or the environment; the first argument is the question. Every
 * run is a paid call to OpenAI.
 */
public final class LlmChatWithOurModelBundleDemo {

    private LlmChatWithOurModelBundleDemo() {
    }

    public static void main(String[] args) {
        // Our models, a chat model per provider family, with an HTTP client of their own that the gateway bundle
        // closes; the configs live in memory. The key stays a placeholder in the store and resolves
        // on every call, here from mc.env.
        LlmChatGatewayRequest request = LlmChatGatewayRequest.of("agent-default", List.of(
                LlmMessage.system("Answer in one short paragraph."),
                LlmMessage.user(DemoConsole.question(args))));
        try (LlmGatewayBundle llm = new LlmGatewayBuilder()
                .standardModelBundle()
                .config(LlmConfig.builder()
                        .name("openai-mini")
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey("${OPENAI_API_KEY}")
                        .build(),
                        LlmConfig.alias("agent-default", "openai-mini"))
                .secretResolver(config -> LlmConfigResolver.resolved(config, DemoConsole.environment()))
                .build()) {
            llm.chatGateway().chatStreaming(request, DemoConsole::print);
        }
    }
}
