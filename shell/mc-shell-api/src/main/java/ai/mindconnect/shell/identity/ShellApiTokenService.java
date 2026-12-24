package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.ShellViewer;

import java.util.List;
import java.util.Optional;

/**
 * Personal API tokens: a script calls the REST API of any application in the shell as the person who issued the
 * token. The secret is handed out once, at issue, and never again.
 */
public interface ShellApiTokenService {

    record Issued(ShellApiToken token, String secret) {

        @Override
        public String toString() {
            return "Issued[" + token + "]";
        }
    }

    Issued issue(ShellViewer owner, String name);

    List<ShellApiToken> list(ShellViewer owner);

    boolean revoke(ShellViewer owner, String tokenId);

    /** Whom a secret stands for; nobody where it is unknown or revoked. */
    Optional<ShellViewer> authenticate(String secret);
}
