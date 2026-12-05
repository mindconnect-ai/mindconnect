package ai.mindconnect.agent.tool.domain;

/**
 * One account a user attached, as a tool sees it.
 *
 * <p>The narrow view on purpose. The entity, its credentials, its encryption
 * and its store live in {@code mc-credentials}; a tool needs none of that, and
 * if this interface were that record, every tool jar would carry the
 * credential store with it. A tool asks for values by name and is done.
 *
 * <p>{@link #value} reads across the readable settings and the secret half
 * alike — which side a field lives on is decided by the provider's schema, and
 * is nothing a tool should have to know.
 */
public interface ToolConnection {

    /** Stable, lowercase, what a call names: {@code "arbeit"}. */
    String key();

    /** What the user called it: {@code "Arbeit"}. */
    String label();

    /** What it connects to — matches {@link ConnectionSpec#provider()}. */
    String provider();

    /** The value of one field of the provider's schema, or null. */
    String value(String field);

    /** True when nothing is known to be wrong with it. */
    boolean usable();

    /**
     * Records that the service behind it refused these credentials in the
     * middle of a call: a revoked sign-in, a changed password. The profile, the
     * tool picker and the chat then say so, and the next call is answered with
     * "connect it again" instead of failing the same way.
     *
     * <p>Called by the code that saw the refusal, right before it reports the
     * failure as it always does. Only for a refusal of the credentials
     * themselves, never for a missing permission on one thing. Does nothing
     * for a connection that does not come from the user's store.
     *
     * @param reason a short sentence for the connection's status; never a secret
     */
    default void reject(String reason) { }
}
