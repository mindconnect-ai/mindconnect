package ai.mindconnect.agent.management.adapter.file;

import java.nio.file.Path;

import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Agents on files under the data directory, a folder per namespace. */
public final class FileAgentRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileAgentRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "agent-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(AgentRepository.class, () -> new FileAgentRepository(dataDir, registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
