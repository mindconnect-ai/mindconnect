package ai.mindconnect.agent.host.runtime;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * While sign-in ({@code auth.enabled}) is off every request is the one dev user: the users of the
 * open default namespace oversee each other's sessions, and the dev user ({@code auth.dev-user})
 * is the installation's admin — unless {@code access.open-default-namespace-overseers} and
 * {@code access.installation-admins} say otherwise. With sign-in on the overseers are off unless set.
 * Sign-in is the host's, not the runtime's: so this is said here, for every host alike.
 */
public final class SignInOffAccess {

    public static final String SIGN_IN = "auth.enabled";
    public static final String DEV_USER = "auth.dev-user";
    public static final String DEFAULT_DEV_USER = "mc_user";

    private SignInOffAccess() {
    }

    /** Whether the host's settings ask users to sign in. */
    public static boolean signInRequired(SettingSource settingSource) {
        return settingSource.get(SIGN_IN).map(Boolean::parseBoolean).orElse(false);
    }

    /** The user every request runs as while sign-in is off. */
    public static String devUser(SettingSource settingSource) {
        return settingSource.get(DEV_USER).orElse(DEFAULT_DEV_USER);
    }

    public static void addTo(ManagementRuntimeBuilder builder, SettingSource settingSource) {
        boolean signInOff = !signInRequired(settingSource);
        if (isUnset(settingSource, AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS.key())) {
            builder.setting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, signInOff);
        }
        if (signInOff && isUnset(settingSource, AccessPlugin.INSTALLATION_ADMINS.key())) {
            builder.setting(AccessPlugin.INSTALLATION_ADMINS, devUser(settingSource));
        }
    }

    private static boolean isUnset(SettingSource settingSource, String key) {
        return settingSource.get(key).isEmpty();
    }
}
