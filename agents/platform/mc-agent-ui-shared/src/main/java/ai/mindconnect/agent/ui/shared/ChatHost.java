package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.ui.endpoint.UiFilter;

import java.util.List;

/**
 * Chat UI: what a host application contributes to the chat — the links (back, session tools, LLM config) and the
 * frame its screens are shown in; without a host NONE applies, so a plain chat renders no dead admin links.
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

    default List<UiFilter> filtersAroundChatScreens() {
        return List.of();
    }
}
