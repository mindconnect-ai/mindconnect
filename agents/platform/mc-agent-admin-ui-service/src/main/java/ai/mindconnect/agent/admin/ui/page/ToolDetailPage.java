package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.ToolDetailComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiPage;

/**
 * Read-only detail page of one tool binding.
 */
public final class ToolDetailPage extends AdminPage {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final ObjectMapper json;

    public ToolDetailPage(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, ObjectMapper json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.json = json;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/agents/" + agent.id().value() + "/tools/" + ToolBindingId.ofOrRandom(tool).value(),
                new ToolDetailComponent(agent, tool, toolRegistry, json).render());
    }
}
