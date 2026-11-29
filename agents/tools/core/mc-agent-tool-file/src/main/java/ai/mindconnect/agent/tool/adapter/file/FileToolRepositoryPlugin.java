package ai.mindconnect.agent.tool.adapter.file;

import java.nio.file.Path;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The operator's tool settings, one file per namespace under the data directory. */
public final class FileToolRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileToolRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "tool-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(ToolRepository.class, () -> new FileToolRepository(dataDir, registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
