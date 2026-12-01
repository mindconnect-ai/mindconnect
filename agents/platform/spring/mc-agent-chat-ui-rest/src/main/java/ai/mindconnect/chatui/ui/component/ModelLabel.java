package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

/**
 * What the composer's model button says: the model the chat really runs on,
 * not the name of the config that points at it. {@code agent-default} tells
 * nobody anything; {@code gpt-5.1} does. An alias is followed to the config
 * it delegates to, and that config's model is shown, its placeholders
 * resolved as a call resolves them.
 *
 * <p>Falls back to the config's own name when there is nothing better to
 * say — no repository, no such config, a broken or circular alias, a
 * config without a model, or a placeholder nothing resolves.
 */
public final class ModelLabel {

    private ModelLabel() {
    }

    public static String of(LlmConfigRepository llmConfigRepository, EnvVarResolver environment, String configName) {
        if (llmConfigRepository == null || configName == null || configName.isBlank()) return configName;
        try {
            return llmConfigRepository.findResolvedByName(configName)
                    .map(LlmConfig::model)
                    .map(environment.shared()::resolve)
                    .map(String::strip)
                    .filter(model -> !model.isBlank())
                    .orElse(configName);
        } catch (IllegalStateException brokenAliasOrUnresolved) {
            return configName;
        }
    }
}
