package ai.mindconnect.agent.management.domain;

import java.util.Locale;

import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;

/**
 * A {@link SessionLifecycleEvent} as a client reads it — the REST user stream
 * ({@code GET /api/users/{userId}/stream}) and the Admin UI's browser stream
 * send this one shape: flat, with a {@code type} discriminator and only the
 * fields that change carries, an enum value in lower snake case as everywhere in the REST API.
 * Whoever wants more reads the session.
 *
 * <table>
 *   <tr><th>type</th><th>fields</th></tr>
 *   <tr><td>{@code session_started}</td><td>{@code sessionId}, {@code agentId}, {@code sessionType}</td></tr>
 *   <tr><td>{@code session_titled}</td><td>{@code sessionId}, {@code title}</td></tr>
 *   <tr><td>{@code session_status}</td><td>{@code sessionId}, {@code status}: {@code idle}, {@code busy},
 *       {@code needs_approval} or {@code needs_input}, for the session and every session beneath it</td></tr>
 *   <tr><td>{@code session_deleted}</td><td>{@code sessionId}</td></tr>
 * </table>
 */
public record ManagedSessionEvent(String type, String sessionId, String status, String title,
                                  String agentId, String sessionType) {

    public static ManagedSessionEvent of(SessionLifecycleEvent event) {
        String session = event.sessionId().value();
        return switch (event) {
            // The stored agent and the kind of session are what the management wrote into the metadata.
            case SessionLifecycleEvent.Opened opened -> new ManagedSessionEvent("session_started", session, null, null,
                    opened.session().metadata().get(ManagedSession.AGENT_ID) instanceof String agentId ? agentId : null,
                    String.valueOf(opened.session().metadata().getOrDefault(ManagedSession.TYPE, ManagedSession.CHAT)));
            case SessionLifecycleEvent.Renamed renamed ->
                    new ManagedSessionEvent("session_titled", session, null, renamed.title(), null, null);
            case SessionLifecycleEvent.StatusChanged changed ->
                    new ManagedSessionEvent("session_status", session, changed.status().name().toLowerCase(Locale.ROOT), null, null, null);
            case SessionLifecycleEvent.Deleted deleted ->
                    new ManagedSessionEvent("session_deleted", session, null, null, null, null);
        };
    }
}
