package ai.mindconnect.agent.tools.todo.adapter.file;

import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The sessions' todo lists on files under the data directory, a folder per namespace. */
public final class FileTodoListRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "todo-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TodoListRepository.class, () -> new FileTodoListRepository(registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
