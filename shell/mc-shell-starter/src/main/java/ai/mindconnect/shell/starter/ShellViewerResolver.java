package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.contribution.ShellViewer;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.Optional;

/** Who an authentication stands for in the shell: the user of a browser login or the owner of an API token, nobody for anything else. */
final class ShellViewerResolver {

    private ShellViewerResolver() {
    }

    static Optional<ShellViewer> viewerOf(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        if (authentication.getPrincipal() instanceof ShellViewer owner) {
            return Optional.of(owner);
        }
        if (!(authentication.getPrincipal() instanceof OidcUser user)) {
            return Optional.empty();
        }
        String id = user.getPreferredUsername() == null ? user.getSubject() : user.getPreferredUsername();
        return Optional.of(new ShellViewer(id, user.getFullName() == null ? id : user.getFullName()));
    }
}
