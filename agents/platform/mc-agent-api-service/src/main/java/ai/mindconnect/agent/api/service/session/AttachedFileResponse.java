package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.api.service.file.FileView;

/**
 * What attaching a file to a chat answers: the {@code file} as stored, the {@code store} its content was indexed
 * into — absent where it was not —, and the {@code message} that says what the agent can do with it now.
 */
public record AttachedFileResponse(FileView file, String store, String message) {
}
