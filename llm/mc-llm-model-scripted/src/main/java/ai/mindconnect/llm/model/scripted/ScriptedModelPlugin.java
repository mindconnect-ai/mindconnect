package ai.mindconnect.llm.model.scripted;

import java.util.List;
import java.util.Map;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The provider {@code scripted} and its model for a runtime: a config of that provider answers from the
 * script in its user message, and no model is asked. Added by a host on purpose — a test server — never
 * found on the class path. A mapper of its own, for the arguments a script writes as JSON: the runtime's
 * mapper is made by the runtime this model is part of.
 */
public final class ScriptedModelPlugin implements Plugin {

    @Override
    public String name() {
        return "scripted-model";
    }

    @Override
    public void install(PluginRegistry registry) {
        ScriptedChatModel model = new ScriptedChatModel(new JsonMapperFactory(List.of()).create());
        registry.contribute(LlmModelProvider.class, ScriptedModelProvider.SCRIPTED);
        registry.contribute(LlmModelBundle.class, () -> Map.of(new LlmModelProviderId(ScriptedModelProvider.SCRIPTED.id()), model));
    }
}
