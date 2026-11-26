package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;
import ai.mindconnect.llm.runtime.api.domain.Cancellation;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.port.out.LlmCallListener;

import java.util.List;

/**
 * One of our providers, OpenAI's Responses API, called directly through the
 * {@link LlmGateway} SPI, without the gateway service: the caller holds the config,
 * with model and key, and hands it in with every request. No routing, no aliases, no
 * retries; that is what {@link LlmChatWithOurProvidersDemo} adds.
 *
 * <p>The key comes from {@code mc.env} or the environment; the first argument is the question. Every
 * run is a paid call to OpenAI.
 */
public final class LlmGatewayWithOurProviderDemo {

    private LlmGatewayWithOurProviderDemo() {
    }

    public static void main(String[] args) {
        LlmConfig config = LlmConfig.openAi("demo", "gpt-5.4-mini", DemoConsole.openAiKey());
        LlmRequest request = LlmRequest.streaming(config.name(), List.of(
                LlmMessage.system("Answer in one short paragraph."),
                LlmMessage.user(DemoConsole.question(args))));
        // Our providers with an HTTP client of their own, closed at the end of the block.
        try (LlmStandardProviders providers = LlmStandardProviders.create()) {
            LlmGateway gateway = providers.chatGateway().get(StandardLlmProvider.OPENAI);
            gateway.chatStreaming(config, request, DemoConsole::print, Cancellation.none(), LlmCallListener.NOOP);
        }
    }
}
