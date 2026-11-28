package ai.mindconnect.agent.trace.adapter;

import java.nio.file.Path;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The traces of the LLM calls on files under the data directory, a folder per namespace. */
public final class FileLlmCallTraceRepositoryPlugin implements Plugin {

    private final Path dataDir;
    private final int maxTracesPerSession;

    /** @param maxTracesPerSession how many traces a session keeps before the oldest go */
    public FileLlmCallTraceRepositoryPlugin(Path dataDir, int maxTracesPerSession) {
        this.dataDir = dataDir;
        this.maxTracesPerSession = maxTracesPerSession;
    }

    @Override
    public String name() {
        return "trace-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmCallTraceRepository.class, () -> new FileLlmCallTraceRepository(dataDir,
                registry.get(ObjectMapper.class), maxTracesPerSession, registry.get(ScopeSupplier.class)));
        // A session's traces go with it.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
    }
}
