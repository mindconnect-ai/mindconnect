package ai.mindconnect.agent.host.runtime;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * A setting of the runtime read from the host's configuration the way the runtime reads it: the setting's key,
 * its former keys, its parser and its default. For what a host decides before the runtime is built — which
 * namespace start-up works in, where the stores keep their data — so it decides as the runtime will.
 */
public final class HostSetting {

    private HostSetting() {
    }

    /** What {@code settingSource} says for {@code setting}, else its default. */
    public static <T> T read(SettingSource settingSource, Setting<T> setting) {
        return registry(settingSource).getSetting(setting);
    }

    /** Where the stores keep what they keep: {@code persistence.kind}, by default {@code file}. */
    public static Persistence persistence(SettingSource settingSource) {
        return registry(settingSource).get(SettingService.class).get(PersistenceSetting.class).kind();
    }

    private static PluginRegistry registry(SettingSource settingSource) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> settingSource);
        return registry;
    }
}
