package ai.mindconnect.agent.loop.adapter.llm;

import java.util.Optional;
import java.util.OptionalInt;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/**
 * One model as the loop's model, with the LLM runtime behind it, which closing ends:
 * {@code try (LlmModel model = LlmModel.of(LlmConfig.openAi("gpt-5.4-mini"))) { … }}.
 * Every agent runs on that config — its name is said once, in the config — and the gateway
 * providers are the ones on the classpath. Any provider's config fits.
 *
 * <p>A program with several models, a store of configs or traces of its calls builds an
 * {@link LlmRuntime} itself and hands its chat to {@link LlmChatModelGateway}.
 */
public final class LlmModel implements ModelGateway, AutoCloseable {

    private final LlmRuntime runtime;
    private final LlmChatModelGateway gateway;

    private LlmModel(LlmRuntime runtime, LlmChatModelGateway gateway) {
        this.runtime = runtime;
        this.gateway = gateway;
    }

    /** The model {@code config} describes. */
    public static LlmModel of(LlmConfig config) {
        LlmRuntime runtime = LlmRuntime.of(config);
        return new LlmModel(runtime, new LlmChatModelGateway(runtime.chat(), config.name(), LlmCallTraceListener.NONE,
                name -> config.name().equals(name) ? Optional.of(config) : Optional.empty(), MediaReader.none()));
    }

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
        return gateway.ask(requestId, sessionId, prompt, events);
    }

    @Override
    public OptionalInt contextWindowTokens(ModelSettings settings) {
        return gateway.contextWindowTokens(settings);
    }

    @Override
    public void cancel(String requestId) {
        gateway.cancel(requestId);
    }

    /** Ends the runtime and with it the providers' HTTP clients. */
    @Override
    public void close() {
        runtime.close();
    }
}
