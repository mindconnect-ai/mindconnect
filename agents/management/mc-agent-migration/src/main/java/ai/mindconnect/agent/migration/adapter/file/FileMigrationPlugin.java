package ai.mindconnect.agent.migration.adapter.file;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.migration.MigrationLog;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeData;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/** The migration log, the earlier runtime's data, the stored namespaces, sessions, agents and workflows of an installation on files, under its data directory. */
public final class FileMigrationPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "migrations";

    @Override
    public String name() {
        return "migrations-file";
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
        registry.provide(MigrationLog.class, () -> new FileMigrationLog(registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
        registry.provide(EarlierRuntimeData.class, () -> new FileEarlierRuntimeData(
                registry.getSetting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.get(ScopeSupplier.class)));
        registry.provide(NamespaceDocuments.class, () -> new FileNamespaceDocuments(
                registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class)));
        registry.provide(StoredDocuments.class, () -> new FileStoredDocuments(
                registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
