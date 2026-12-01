package ai.mindconnect.agent.loop.builder;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * Which of the three ways a builder was told its model: configs through our models, an LLM chat
 * gateway built elsewhere, or a {@link ModelGateway} of one's own. At most one may be given, since
 * two would leave open which one an agent asks — a session runtime may also have its model from a
 * plugin, so none is the builder's to refuse; {@code defaultModel} goes with the first two, where
 * it names a config, and not with a model gateway of one's own, which reads an agent's model
 * settings itself. Public because the session builder of {@code mc-agent-session-builder} decides
 * the same way; a program uses the builders, not this.
 *
 * @param config       the configs given to {@code model(LlmConfig...)}; empty when none were
 * @param chatGateway  the gateway given to {@code chatGateway(...)}, or {@code null}
 * @param defaultModel the config an agent runs on when its model settings name none, or {@code null}
 * @param modelGateway the gateway given to {@code modelGateway(...)}, or {@code null}
 */
public record ModelChoice(List<LlmConfig> configs, LlmChatGateway chatGateway, String defaultModel,
                          ModelGateway modelGateway) {

    public ModelChoice {
        configs = List.copyOf(configs);
    }

    /** Was the model given one of the three ways? */
    public boolean isGiven() {
        return !configs.isEmpty() || chatGateway != null || modelGateway != null;
    }

    /**
     * @throws IllegalStateException when more than one way was given, when {@code defaultModel} comes
     *                               with a model gateway of one's own, or when it names none of the
     *                               configs given
     */
    public void check() {
        List<String> given = new ArrayList<>();
        if (!configs.isEmpty()) given.add("model(LlmConfig...)");
        if (chatGateway != null) given.add("chatGateway(LlmChatGateway)");
        if (modelGateway != null) given.add("modelGateway(ModelGateway)");
        if (given.size() > 1) {
            throw new IllegalStateException("The model is given twice, by " + String.join(" and by ", given)
                    + ": call only one of them");
        }
        if (defaultModel != null && modelGateway != null) {
            throw new IllegalStateException("defaultModel(String) names a configs of the LLM gateway; a "
                    + "modelGateway(ModelGateway) of your own reads an agent's model settings itself");
        }
        if (defaultModel != null && !configs.isEmpty()
                && configs.stream().noneMatch(one -> one.name().equals(defaultModel))) {
            throw new IllegalStateException("defaultModel(\"" + defaultModel + "\") names none of the configs "
                    + "given to model(LlmConfig...)");
        }
    }

    /** The config an agent that names none runs on: the one {@code defaultModel} names, else the first given. */
    public String defaultConfig() {
        return defaultModel != null || configs.isEmpty() ? defaultModel : configs.get(0).name();
    }
}
