package ai.mindconnect.agent.chat.ui.command;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;

/**
 * Chat UI: a command line as it reaches its command — the chat it was typed in, opened for the caller, what followed
 * the command's name, trimmed and empty where nothing did, and who typed it.
 */
public record ChatCommandRequest(ManagedSessionHandle chat, String argument, UserId user) {
}
