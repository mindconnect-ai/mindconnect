package ai.mindconnect.agent.api.service.profile;

/**
 * Who the caller is to this application: the id every other answer names them by, what the sign-in told about
 * them, the namespace the request works in and whether they manage it, the time zone they chose
 * ({@code timeZone}, null when none) and the one their agents read times in ({@code effectiveTimeZone}).
 */
public record ProfileView(String userId, String displayName, String email, String namespace,
                          boolean managesNamespace, String timeZone, String effectiveTimeZone) {
}
