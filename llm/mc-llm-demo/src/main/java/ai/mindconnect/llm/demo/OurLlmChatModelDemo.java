package ai.mindconnect.llm.demo;

import ai.mindconnect.llm.gateway.service.LlmModelRequestMapper;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

import java.util.List;

/**
 * One of our chat models, OpenAI's Responses API, called directly through the
 * {@link LlmChatModel} port of the model API, without the gateway: the caller holds the config, with model
 * and key, and turns it into the endpoint and the resolved request a model takes. No routing, no aliases, no
 * retries; that is what {@link LlmChatWithOurModelBundleDemo} adds.
 *
 * <p>The key comes from {@code mc.env} or the environment; the first argument is the question. Every
 * run is a paid call to OpenAI.
 */
public final class OurLlmChatModelDemo {

    private OurLlmChatModelDemo() {
    }

    public static void main(String[] args) {
        LlmConfig config = LlmConfig.builder()
                .name("demo")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(DemoConsole.openAiKey())
                .build();
        LlmChatGatewayRequest request = LlmChatGatewayRequest.of(config.name(), List.of(
                LlmMessage.system("Answer in one short paragraph."),
                LlmMessage.user(DemoConsole.question(args))));
        // Our models with an HTTP client of their own, closed at the end of the block.
        try (LlmStandardModelBundle bundle = LlmStandardModelBundle.create()) {
            LlmChatModel chatModel = bundle.chatModel().get(StandardLlmModelProviderId.OPENAI.id());
            chatModel.chatStreaming(LlmModelRequestMapper.endpoint(config),
                    LlmModelRequestMapper.chatRequest(config, request), DemoConsole::print, Cancellation.none(),
                    LlmCallListener.NOOP);
        }
    }
}
