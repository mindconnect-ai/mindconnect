package ai.mindconnect.adminui.ui.page;

import ai.mindconnect.adminui.ui.AdminPage;
import ai.mindconnect.adminui.ui.component.ToolFormComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiPage;

/**
 * Tool create/edit form for an agent. Same page for both modes — the
 * wrapped {@link ToolFormComponent} accepts {@code null} as the
 * "new tool" marker.
 */
public final class ToolFormPage extends AdminPage {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final JsonMapperFactory json;

    /**
     * @param tool {@code null} for the new-tool form, a populated
     *             {@link ToolBinding} for the edit form
     */
    public ToolFormPage(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, JsonMapperFactory json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.json = json;
    }

    @Override
    public UiPage render() {
        String url = tool == null
                ? "/admin/agents/" + agent.id().value() + "/tools/new"
                : "/admin/agents/" + agent.id().value() + "/tools/" + ToolBindingId.ofOrRandom(tool).value() + "/edit";
        return UiPage.of(url,
                new ToolFormComponent(agent, tool, toolRegistry, json).render());
    }
}
