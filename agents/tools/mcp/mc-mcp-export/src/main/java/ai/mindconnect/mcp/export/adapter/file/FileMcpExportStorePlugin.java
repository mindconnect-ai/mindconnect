package ai.mindconnect.mcp.export.adapter.file;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/** The MCP exports on files under the data directory, a folder per namespace. */
public final class FileMcpExportStorePlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "mcp-exports";

    @Override
    public String name() {
        return "mcp-export-store-file";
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
        registry.provide(McpExportRepository.class, () -> new FileMcpExportRepository(
                registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ScopeSupplier.class),
                registry.get(ObjectMapper.class)));
    }
}
