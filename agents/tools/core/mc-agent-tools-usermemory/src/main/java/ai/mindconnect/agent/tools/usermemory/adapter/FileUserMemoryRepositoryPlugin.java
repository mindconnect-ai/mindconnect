package ai.mindconnect.agent.tools.usermemory.adapter;

import java.nio.file.Path;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.usermemory.UserMemoryRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** What the agents remember of their users, on files under the data directory. */
public final class FileUserMemoryRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileUserMemoryRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "user-memory-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserMemoryRepository.class, () -> new FileUserMemoryRepository(dataDir, registry.get(ScopeSupplier.class)));
    }
}
