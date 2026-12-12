package ai.mindconnect.agent.admin.ui.page;

import java.util.Set;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.ToolFormComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiPage;

/**
 * Tool create/edit form for an agent, one page for both modes.
 */
public final class ToolFormPage extends AdminPage {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final Set<String> derived;
    private final ObjectMapper json;

    /**
     * @param tool    {@code null} for the new-tool form
     * @param derived the tools the session's plugins offer by themselves, which the form does not offer
     */
    public ToolFormPage(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, Set<String> derived,
                        ObjectMapper json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.derived = derived;
        this.json = json;
    }

    @Override
    public UiPage render() {
        String url = tool == null
                ? "/admin/agents/" + agent.id().value() + "/tools/new"
                : "/admin/agents/" + agent.id().value() + "/tools/" + ToolBindingId.ofOrRandom(tool).value() + "/edit";
        return UiPage.of(url,
                new ToolFormComponent(agent, tool, toolRegistry, derived, json).render());
    }
}
