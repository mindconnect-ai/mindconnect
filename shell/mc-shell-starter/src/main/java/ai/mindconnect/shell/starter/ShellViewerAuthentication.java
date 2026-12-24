package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.contribution.ShellViewer;
import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.util.List;

/** The caller of a request that came with a personal API token: the person who issued it. */
final class ShellViewerAuthentication extends AbstractAuthenticationToken {

    private final ShellViewer viewer;

    ShellViewerAuthentication(ShellViewer viewer) {
        super(List.of());
        this.viewer = viewer;
        setAuthenticated(true);
    }

    @Override
    public ShellViewer getPrincipal() {
        return viewer;
    }

    @Override
    public Object getCredentials() {
        return null;
    }
}
