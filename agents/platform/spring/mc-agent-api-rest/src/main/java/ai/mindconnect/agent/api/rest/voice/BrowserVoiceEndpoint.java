package ai.mindconnect.agent.api.rest.voice;

/**
 * Where a page of the server's own UI opens a voice conversation, riding the
 * browser's login session rather than a bearer token. A bean of it exists only
 * while a voice module serves that path, so a page that offers a voice control
 * asks for this bean instead of depending on the module.
 *
 * @param path the WebSocket path, behind the session security of the UI
 */
public record BrowserVoiceEndpoint(String path) {
}
