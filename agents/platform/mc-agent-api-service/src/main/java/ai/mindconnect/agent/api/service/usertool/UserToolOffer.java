package ai.mindconnect.agent.api.service.usertool;

import java.util.List;

/**
 * Something a user may add to their chats: one tool, or a set of {@code tools} that is added whole. A new user
 * tool names it by {@code toolName}; {@code connectionProvider} names the service an account is needed for.
 */
public record UserToolOffer(String toolName, String label, boolean set, List<String> tools, String connectionProvider) {
}
