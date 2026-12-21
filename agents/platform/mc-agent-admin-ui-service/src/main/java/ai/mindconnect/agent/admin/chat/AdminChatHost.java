package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.ui.endpoint.UiFilter;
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
 * Embedded chat in the admin UI: the links the admin adds to the chat, back to the agent, the
 * session inspection dialogs and the LLM config, and the admin layout around the chat's screens.
 */
public class AdminChatHost implements ChatHost {

    private final UiFilter adminLayout;

    public AdminChatHost(UiFilter adminLayout) {
        this.adminLayout = adminLayout;
    }

    @Override
    public List<UiFilter> filtersAroundChatScreens() {
        return List.of(adminLayout);
    }

    @Override
    public String backHref(AgentId agentId, SessionId sessionId) {
        return AgentListPage.NAVIGATE + "/" + agentId.value() + "?section=sessions&row=" + sessionId.value();
    }

    @Override
    public List<ToolLink> sessionTools(SessionId sessionId) {
        String id = sessionId.value();
        return List.of(
                new ToolLink("memory", "Working Memory", "chart", inDialog(SessionRoutes.WORKING_MEMORY, id)),
                new ToolLink("traces", "Traces", "list", inDialog(SessionTraceRoutes.LIST, id)),
                new ToolLink("todos", "Todos", "check", inDialog(SessionRoutes.TODOS, id)),
                new ToolLink("files", "Files", "folder", inDialog(SessionFileRoutes.BROWSE, id)),
                new ToolLink("usage", "Usage and cost", "coins", inDialog(SessionUsageRoutes.SESSION_USAGE, id)));
    }

    private static String inDialog(UiRoute route, String sessionId) {
        return route.to(sessionId).query("dialog", true).url();
    }

    @Override
    public boolean showsChatHistory() {
        return true;
    }

    @Override
    public String llmConfigHref(String configName) {
        return LlmConfigRoutes.DETAIL_BY_NAME.url(configName);
    }
}
