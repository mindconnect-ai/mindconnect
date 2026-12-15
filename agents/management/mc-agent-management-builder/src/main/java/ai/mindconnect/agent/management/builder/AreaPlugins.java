package ai.mindconnect.agent.management.builder;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.llm.ModelGatewayPlugin;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionPlugin;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;

/**
 * The areas beside the agents every installation has: the uploads, the files attached to a session, the
 * workflows and transcription; and, where the host's registry brings a model bundle and the program names no
 * model, the models of the stored LLM configs. Installed into the registry before the session runtime's
 * plugins, right after what the host installed there itself; a kind the program hands over or leaves out is
 * not installed here.
 */
final class AreaPlugins {

    private AreaPlugins() {
    }

    static List<Plugin> of(PluginRegistry registry, ManagementPart part) {
        boolean storedModels = !part.modelGiven && registry.provides(LlmModelBundle.class);
        List<Plugin> plugins = new ArrayList<>(List.of(new FileStorePlugin(), new SessionAttachmentPlugin()));
        if (storedModels) {
            plugins.add(new LlmConfigPlugin());
        }
        plugins.add(new WorkflowRepositoryPlugin());
        if (storedModels) {
            plugins.addAll(List.of(new LlmGatewayPlugin(), new ModelGatewayPlugin()));
        }
        plugins.add(new TranscriptionPlugin());
        return plugins.stream().filter(plugin -> !part.left.contains(plugin.getClass())
                && part.plugins.stream().noneMatch(given -> given.getClass() == plugin.getClass())).toList();
    }
}
