package ai.mindconnect.agent.starter.session;

import org.springframework.core.env.Environment;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;

/**
 * While sign-in ({@code mindconnect.auth.enabled}) is off every request is the one dev user: the users of the
 * open default namespace oversee each other's sessions, and the dev user ({@code mindconnect.auth.dev-user})
 * is the installation's admin — unless {@code mindconnect.access.open-default-namespace-overseers} and
 * {@code mindconnect.access.installation-admins} say otherwise. With sign-in on the overseers are off unless set.
 * Sign-in is the application's, not the runtime's: so this is said here.
 */
final class SignInOffAccess {

    private SignInOffAccess() {
    }

    static void addTo(ManagementRuntimeBuilder builder, Environment environment) {
        boolean signInOff = !environment.getProperty("mindconnect.auth.enabled", Boolean.class, false);
        if (environment.getProperty("mindconnect." + AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS.key()) == null) {
            builder.setting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, signInOff);
        }
        if (signInOff && environment.getProperty("mindconnect." + AccessPlugin.INSTALLATION_ADMINS.key()) == null) {
            builder.setting(AccessPlugin.INSTALLATION_ADMINS, environment.getProperty("mindconnect.auth.dev-user", "mc_user"));
        }
    }
}
