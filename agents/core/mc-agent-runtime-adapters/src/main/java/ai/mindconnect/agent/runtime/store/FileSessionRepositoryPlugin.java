package ai.mindconnect.agent.runtime.store;

import java.nio.file.Path;
import java.time.Clock;

import ai.mindconnect.agent.runtime.store.SessionMessageRepository;
import ai.mindconnect.agent.runtime.store.SessionRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Sessions and their messages on files under the data directory, a folder per namespace. */
public final class FileSessionRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileSessionRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "session-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SessionRepository.class, () -> new FileSessionRepository(dataDir, registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
        registry.provide(SessionMessageRepository.class, () -> new FileSessionMessageRepository(dataDir,
                registry.get(ObjectMapper.class), registry.get(ScopeSupplier.class), Clock.systemUTC()));
    }
}
