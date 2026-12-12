package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.loop.domain.ToolBinding;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.AgentDetailComponent;
import ai.mindconnect.agent.admin.ui.component.SessionTableComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Agent detail page with the Details / Tools / Sessions tabs. The
 * {@code initialSection} / {@code selectedRowId} deep-link the user back to a
 * tab and row after an add/edit/copy round-trip.
 */
public final class AgentDetailPage extends AdminPage {

    private final ManagedAgent agent;
    private final String userId;
    private final SessionManagement sessionManagement;
    private final String initialSection;
    private final String selectedRowId;
    private final ObjectMapper json;
    private ai.mindconnect.ui.model.UiNode memoryTab;

    public AgentDetailPage(ManagedAgent agent, String userId,
                           SessionManagement sessionManagement, ObjectMapper json) {
        this(agent, userId, sessionManagement, null, null, json);
    }

    public AgentDetailPage(ManagedAgent agent, String userId,
                           SessionManagement sessionManagement,
                           String initialSection, String selectedRowId, ObjectMapper json) {
        this.agent = agent;
        this.userId = userId;
        this.sessionManagement = sessionManagement;
        this.initialSection = initialSection;
        this.selectedRowId = selectedRowId;
        this.json = json;
    }

    private java.util.function.Predicate<String> asksByDefault = name -> false;

    /** Which tools ask by default, for the Tools tab ({@code ToolTableComponent.asksByDefault}). */
    public AgentDetailPage asksByDefault(java.util.function.Predicate<String> toolName) {
        this.asksByDefault = toolName;
        return this;
    }

    private java.util.function.Function<ToolBinding, String> availability = tool -> "";

    /** Whether each tool is there in this installation, for the Tools tab ({@code ToolTableComponent.availability}). */
    public AgentDetailPage availability(java.util.function.Function<ToolBinding, String> tool) {
        this.availability = tool;
        return this;
    }

    /** The "Memory" tab — what this agent keeps about its users; {@code null} leaves it out. */
    public AgentDetailPage memoryTab(ai.mindconnect.ui.model.UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/agents/" + agent.id().value(), detail(initialSection, selectedRowId).render());
    }

    private AgentDetailComponent detail(String section, String row) {
        return new AgentDetailComponent(agent, userId, sessionManagement, section, row, json)
                .memoryTab(memoryTab).asksByDefault(asksByDefault).availability(availability);
    }

    /** After a session delete, so the row disappears without re-fetching the whole page. */
    public UiPatch refreshSessions() {
        var table = new SessionTableComponent(agent.id(), userId,
                sessionManagement);
        return patch(UiPatch.Operation.replace(table.id(), table.render()));
    }

    /**
     * After the tools changed in place: the tabs redrawn on the Tools tab, since its label counts
     * them and a tab label is no node a patch can reach on its own.
     */
    public UiPatch refreshTools() {
        var page = detail("tools", null).render();
        return patch(UiPatch.Operation.replace(page.getId(), page));
    }
}
