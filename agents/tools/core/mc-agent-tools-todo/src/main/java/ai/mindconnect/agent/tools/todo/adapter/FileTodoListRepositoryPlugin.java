package ai.mindconnect.agent.tools.todo.adapter;

import java.nio.file.Path;

import ai.mindconnect.agent.management.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The sessions' todo lists on files under the data directory, a folder per namespace. */
public final class FileTodoListRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileTodoListRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "todo-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TodoListRepository.class, () -> new FileTodoListRepository(dataDir, registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
        // A session's todo list goes with it.
        registry.contribute(SessionCleanup.class, session -> registry.get(TodoListRepository.class).deleteBySession(session.id()));
    }
}
