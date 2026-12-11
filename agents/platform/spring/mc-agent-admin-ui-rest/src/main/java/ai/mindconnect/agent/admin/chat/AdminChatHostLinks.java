package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.ChatHostLinks;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * What the admin UI adds to the chat surface: the way back to the agent, the
 * inspection dialogs (working memory, traces, todos, files, usage and cost) and the link
 * to the session's LLM config.
 *
 * <p>These all point at {@code /admin/api/**}, which is exactly why they live
 * here and not in the chat module — a standalone chat app publishes no such
 * bean and renders none of them.
 */
@Component
public class AdminChatHostLinks implements ChatHostLinks {

    @Override
    public String backHref(AgentId agentId, SessionId sessionId) {
        return "/admin/agents/" + agentId.value() + "?section=sessions&row=" + sessionId.value();
    }

    @Override
    public List<ToolLink> sessionTools(SessionId sessionId) {
        String base = "/admin/api/sessions/" + sessionId.value();
        return List.of(
                new ToolLink("memory",    "Working Memory", "chart",  base + "/memory?dialog=true"),
                new ToolLink("traces",    "Traces",         "list",   base + "/traces?dialog=true"),
                new ToolLink("todos",     "Todos",          "check",  base + "/todos?dialog=true"),
                new ToolLink("files",     "Files",          "folder", base + "/files?dialog=true"),
                new ToolLink("usage",     "Usage and cost", "coins",  base + "/usage?dialog=true"));
    }

    @Override
    public String llmConfigHref(String configName) {
        return "/admin/api/llm-configs/byName/" + configName;
    }
}
