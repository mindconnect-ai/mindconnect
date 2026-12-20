package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

import java.util.List;

/**
 * Chat UI: the links a host application contributes to the chat (back, session tools, LLM config);
 * without a host bean NONE applies, so a plain chat renders no dead admin links.
 */
public interface ChatHost {

    ChatHost NONE = new ChatHost() {};

    record ToolLink(String id, String label, String icon, String url) {}

    default String backHref(AgentId agentId, SessionId sessionId) {
        return null;
    }

    default List<ToolLink> sessionTools(SessionId sessionId) {
        return List.of();
    }

    default String llmConfigHref(String configName) {
        return null;
    }

    /** True when the host lists the user's chats itself, from a {@link ChatHistorySource}, on every page. */
    default boolean showsChatHistory() {
        return false;
    }
}
