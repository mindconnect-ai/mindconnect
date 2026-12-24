package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.identity.ShellUserService;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/** Tells the user service who signed in at the browser. */
final class SignInRecorder {

    private final ShellUserService users;

    SignInRecorder(ShellUserService users) {
        this.users = users;
    }

    @EventListener
    void signedIn(InteractiveAuthenticationSuccessEvent signIn) {
        ShellViewerResolver.viewerOf(signIn.getAuthentication()).ifPresent(viewer -> users.recordSignIn(viewer,
                signIn.getAuthentication().getPrincipal() instanceof OidcUser user ? user.getEmail() : null));
    }
}
