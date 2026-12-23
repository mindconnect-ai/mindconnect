package ai.mindconnect.agent.api.service.apitoken;

/** A token just made, with its {@code secret}: answered this once, since only a hash of it is stored. */
public record IssuedApiToken(ApiTokenView token, String secret) {
}
