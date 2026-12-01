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
import ai.mindconnect.plugin.Setting;

/** The migration log, the earlier runtime's data, the stored namespaces, sessions, agents and workflows of an installation on files, under its data directory. */
public final class FileMigrationPlugin implements Plugin {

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
        registry.provide(MigrationLog.class, () -> new FileMigrationLog(registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
        registry.provide(EarlierRuntimeData.class, () -> new FileEarlierRuntimeData(
                registry.setting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.get(ScopeSupplier.class)));
        registry.provide(NamespaceDocuments.class, () -> new FileNamespaceDocuments(
                registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class)));
        registry.provide(StoredDocuments.class, () -> new FileStoredDocuments(
                registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
