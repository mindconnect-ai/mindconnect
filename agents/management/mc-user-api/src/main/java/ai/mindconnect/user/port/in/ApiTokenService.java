package ai.mindconnect.user.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.ApiTokenId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Issues, checks and revokes personal API tokens.
 *
 * <p>A secret is {@value #PREFIX} followed by 32 random bytes, base64url. With
 * that much entropy a plain SHA-256 is the right stored form: nobody can guess
 * a secret from its hash, and a request is authenticated by one lookup of the
 * hash — a slow password hash would buy nothing and cost every API call. The
 * secret leaves this class exactly once, in {@link Issued}.
 */
public interface ApiTokenService {

    /** Every secret starts with this, so a request can tell an API token from a JWT at a glance. */
    String PREFIX = "mct_";

    /** The longest name a token may have. */
    int MAX_NAME_LENGTH = 100;

    /** A freshly issued token and its secret — the only time the secret is available. */
    record Issued(ApiToken token, String secret) {

        /** The secret is shown to its owner once, never in a log or an exception message. */
        @Override
        public String toString() {
            return "Issued[" + token + "]";
        }
    }

    /** Whether {@code value} has the shape of one of our secrets — not whether it is valid. */
    static boolean looksLikeApiToken(String value) {
        return value != null && value.startsWith(PREFIX) && value.length() > PREFIX.length();
    }

    /**
     * Issues a token for {@code owner}.
     *
     * @param name      what the owner calls it; required, at most {@value #MAX_NAME_LENGTH} characters
     * @param expiresAt when it stops working; null for never, otherwise in the future
     * @throws IllegalArgumentException for a blank or overlong name or an expiry that has passed
     */
    Issued issue(UserId owner, String name, Instant expiresAt);

    /** The owner's tokens, newest first. */
    List<ApiToken> list(UserId owner);

    /**
     * Revokes one of the owner's tokens.
     *
     * @return false when there is no such token or it belongs to someone else — the two
     *         are deliberately indistinguishable to the caller
     */
    boolean revoke(UserId owner, ApiTokenId id);

    /**
     * The token a secret belongs to, if the secret is one of ours and has not
     * expired. Records the use, at most once a minute.
     */
    Optional<ApiToken> authenticate(String secret);
}
