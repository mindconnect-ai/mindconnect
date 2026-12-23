package ai.mindconnect.agent.api.service.apitoken;

import java.time.Instant;

/** What a caller says to have a token made: its name and when it expires, never when {@code expiresAt} is left out. */
public record NewApiToken(String name, Instant expiresAt) {
}
