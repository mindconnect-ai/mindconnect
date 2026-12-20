package ai.mindconnect.agent.tools.todo.adapter.file;

import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.tools.todo.TodoListRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** The sessions' todo lists on files under the data directory, a folder per namespace. */
public final class FileTodoListRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "todo-lists";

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
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(TodoListRepository.class, () -> new FileTodoListRepository(registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
