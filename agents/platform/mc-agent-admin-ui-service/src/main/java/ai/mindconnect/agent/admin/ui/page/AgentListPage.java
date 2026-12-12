package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.AgentListComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import java.util.List;
import ai.mindconnect.ui.model.UiPage;

/**
 * The agent list at {@code /admin/agents}.
 */
public final class AgentListPage extends AdminPage {

    private final List<ManagedAgent> agents;
    private final String query;

    public AgentListPage(List<ManagedAgent> agents) {
        this(agents, null);
    }

    public AgentListPage(List<ManagedAgent> agents, String query) {
        this.agents = agents;
        this.query = query;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/agents", new AgentListComponent(agents, query).render());
    }
}
