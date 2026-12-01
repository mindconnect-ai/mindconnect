package ai.mindconnect.agent.loop.adapter.llm;

import java.util.List;
import java.util.OptionalInt;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * Configs as the loop's model, with the LLM gateway bundle behind it, which closing ends. An agent
 * runs on the config its model settings name, one that names none on the default config —
 * the name is said once, in the config — and any provider's config fits.
 * {@code AgentLoopBuilder.model(LlmConfig...)} of {@code mc-agent-loop-builder} makes one.
 *
 * <p>A program with several models, a store of configs or traces of its calls hands the chat gateway of
 * its {@link LlmGatewayBundle} to {@link LlmChatModelGateway} instead.
 */
public final class LlmModel implements ModelGateway, AutoCloseable {

    private final LlmGatewayBundle gatewayBundle;
    private final LlmChatModelGateway gateway;

    /**
     * @param gatewayBundle the gateway bundle that knows every one of {@code configs}; the model owns it and closes it
     * @param defaultConfig the name of the config an agent runs on when its model settings name none
     */
    public LlmModel(LlmGatewayBundle gatewayBundle, List<LlmConfig> configs, String defaultConfig) {
        this.gatewayBundle = gatewayBundle;
        List<LlmConfig> known = List.copyOf(configs);
        this.gateway = new LlmChatModelGateway(gatewayBundle.chatGateway(), defaultConfig, LlmCallTraceListener.NONE,
                name -> known.stream().filter(one -> one.name().equals(name)).findFirst(), MediaReader.none());
    }

    @Override
    public LlmAnswer ask(String turnId, String sessionId, LlmPrompt prompt, TurnEventListener turnEventListener) {
        return gateway.ask(turnId, sessionId, prompt, turnEventListener);
    }

    @Override
    public OptionalInt contextWindowTokens(ModelSettings settings) {
        return gateway.contextWindowTokens(settings);
    }

    @Override
    public void cancel(String turnId) {
        gateway.cancel(turnId);
    }

    /** Ends the gateway bundle and with it the model bundles' HTTP clients. */
    @Override
    public void close() {
        gatewayBundle.close();
    }
}
