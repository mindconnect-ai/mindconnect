package ai.mindconnect.agent.host.runtime;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * How every host begins its one runtime, whatever framework wires it: the scope it works in, the
 * settings its plugins read and the data directory, which is a setting too. The host adds the
 * plugins only it knows and installs.
 */
public final class HostRuntime {

    private HostRuntime() {
    }

    public static ManagementRuntimeBuilder builder(ThreadBoundScopeSupplier scope, SettingSource settingSource) {
        return new ManagementRuntimeBuilder().scope(scope)
                .settingSource(settingSource)
                .dataDirectory(HostSetting.read(settingSource, InstallationSetting.DATA_DIRECTORY))
                .userHomes();
    }

    /** The scope of a host with one namespace, the configured one, whose system acts where nothing is bound. */
    public static ThreadBoundScopeSupplier homeScope(SettingSource settingSource) {
        return ScopeSupplier.withHome(new Namespace(HostSetting.read(settingSource, SharedSetting.NAMESPACE)));
    }
}
