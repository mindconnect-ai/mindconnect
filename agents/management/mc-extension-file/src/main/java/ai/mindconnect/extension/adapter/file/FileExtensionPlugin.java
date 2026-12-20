package ai.mindconnect.extension.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.plugin.ExtensionPlugin;
import ai.mindconnect.extension.plugin.ExtensionRepositoryFactory;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The extensions' decisions on files, written by the runtime's mapper: a
 * namespace's under {@code <dataDir>/<namespace>/system}, the brands' under
 * {@code <dataDir>/system/extension-brands}.
 */
public final class FileExtensionPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "extensions";

    @Override
    public String name() {
        return "extensions-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(ExtensionRepositoryFactory.class, () -> stores(registry));
    }

    private static ExtensionRepositoryFactory stores(PluginRegistry registry) {
        Path dataDir = registry.getSetting(SharedSetting.DATA_DIRECTORY);
        ObjectMapper json = registry.get(ObjectMapper.class);
        ScopeSupplier scope = registry.get(ScopeSupplier.class);
        return new ExtensionRepositoryFactory() {
            @Override public ExtensionActivationRepository activations() {
                return new FileExtensionActivationRepository(dataDir, json, scope);
            }
            @Override public InstalledSeedRepository installedSeeds() {
                return new FileInstalledSeedRepository(dataDir, json, scope);
            }
            @Override public BrandActivationRepository brands() { return new FileBrandActivationRepository(dataDir, json); }
        };
    }
}
