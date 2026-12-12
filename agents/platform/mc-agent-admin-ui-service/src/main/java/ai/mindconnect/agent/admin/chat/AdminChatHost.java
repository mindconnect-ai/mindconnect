package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.agent.admin.ui.route.LlmConfigRoutes;
import ai.mindconnect.agent.admin.ui.route.SessionUsageRoutes;
import ai.mindconnect.agent.admin.ui.route.SessionFileRoutes;
import ai.mindconnect.agent.admin.ui.route.SessionTraceRoutes;
import ai.mindconnect.agent.admin.ui.route.SessionRoutes;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.ui.shared.ChatHost;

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
public class AdminChatHost implements ChatHost {

    @Override
    public String backHref(AgentId agentId, SessionId sessionId) {
        return AgentListPage.NAVIGATE + "/" + agentId.value() + "?section=sessions&row=" + sessionId.value();
    }

    @Override
    public List<ToolLink> sessionTools(SessionId sessionId) {
        String id = sessionId.value();
        return List.of(
                new ToolLink("memory", "Working Memory", "chart", inDialog(SessionRoutes.MEMORY, id)),
                new ToolLink("traces", "Traces", "list", inDialog(SessionTraceRoutes.TRACES, id)),
                new ToolLink("todos", "Todos", "check", inDialog(SessionRoutes.TODOS, id)),
                new ToolLink("files", "Files", "folder", inDialog(SessionFileRoutes.BROWSE, id)),
                new ToolLink("usage", "Usage and cost", "coins", inDialog(SessionUsageRoutes.SESSION_USAGE, id)));
    }

    private static String inDialog(UiRoute route, String sessionId) {
        return route.to(sessionId).query("dialog", true).url();
    }

    @Override
    public String llmConfigHref(String configName) {
        return LlmConfigRoutes.DETAIL_BY_NAME.url(configName);
    }
}
