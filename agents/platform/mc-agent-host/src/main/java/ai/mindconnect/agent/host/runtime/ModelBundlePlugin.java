package ai.mindconnect.agent.host.runtime;

import java.util.List;

import ai.mindconnect.llm.model.assemblyai.AssemblyAiModelBundle;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The runtime's one model bundle: our models, the standard ones and AssemblyAI's, with the bundles plugins
 * contribute as {@link LlmModelBundle} beside them.
 */
public final class ModelBundlePlugin implements Plugin {

    @Override
    public String name() {
        return "model-bundles";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmModelBundle.class, () -> new ApplicationModelBundle(
                List.of(StandardLlmModelBundle.create(), AssemblyAiModelBundle.create()),
                () -> registry.all(LlmModelBundle.class)));
    }
}
