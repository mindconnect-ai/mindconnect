package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

import java.util.List;

/**
 * The links a host application contributes to the chat surface.
 *
 * <p>The chat only knows its own routes; a plain chat must not render dead
 * links into an admin it does not ship. Without a host bean, {@link #NONE}
 * applies.
 */
public interface ChatHostLinks {

    ChatHostLinks NONE = new ChatHostLinks() {};

    /** One host-contributed action in the message list's header. */
    record ToolLink(String id, String label, String icon, String url) {}

    /** Where "back" leads, or {@code null} for no back action. */
    default String backHref(AgentId agentId, SessionId sessionId) {
        return null;
    }

    /** Dialogs the host offers over the running conversation (memory, traces, …). */
    default List<ToolLink> sessionTools(SessionId sessionId) {
        return List.of();
    }

    /** Href for an LLM config, or {@code null} to render the name as plain text. */
    default String llmConfigHref(String configName) {
        return null;
    }
}
