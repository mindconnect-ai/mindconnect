package ai.mindconnect.adminui.ui.page;

import ai.mindconnect.adminui.ui.AdminPage;
import ai.mindconnect.adminui.ui.component.AgentDetailComponent;
import ai.mindconnect.adminui.ui.component.SessionTableComponent;
import ai.mindconnect.adminui.ui.component.ToolTableComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Agent detail page with the Details / Tools / Sessions tabs. Holds
 * the full-render and the two patch entry points the controller
 * targets after Delete-Session and Delete-Tool — those are the only
 * incremental updates the page supports today.
 *
 * <p>The {@code initialSection} / {@code selectedRowId} let the
 * controller deep-link the user back to a specific tab+row after an
 * add/edit/copy round-trip.
 */
public final class AgentDetailPage extends AdminPage {

    private final ManagedAgent agent;
    private final String userId;
    private final SessionManagement sessionManagement;
    private final String initialSection;
    private final String selectedRowId;
    private final JsonMapperFactory json;
    private ai.mindconnect.ui.model.UiNode memoryTab;

    public AgentDetailPage(ManagedAgent agent, String userId,
                           SessionManagement sessionManagement, JsonMapperFactory json) {
        this(agent, userId, sessionManagement, null, null, json);
    }

    public AgentDetailPage(ManagedAgent agent, String userId,
                           SessionManagement sessionManagement,
                           String initialSection, String selectedRowId, JsonMapperFactory json) {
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

    /** The "Memory" tab — what this agent keeps about its users; {@code null} leaves it out. */
    public AgentDetailPage memoryTab(ai.mindconnect.ui.model.UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    @Override
    public UiPage render() {
        var detail = new AgentDetailComponent(agent, userId, sessionManagement,
                initialSection, selectedRowId, json).memoryTab(memoryTab).asksByDefault(asksByDefault);
        return UiPage.of("/admin/agents/" + agent.id().value(), detail.render());
    }

    /**
     * REPLACE patch for the Sessions table — called after a session
     * delete so the row disappears without re-fetching the whole
     * detail page.
     */
    public UiPatch refreshSessions() {
        var table = new SessionTableComponent(agent.id(), userId,
                sessionManagement);
        return patch(UiPatch.Operation.replace(table.id(), table.render()));
    }

    /**
     * REPLACE patch for the Tools table — called after a tool delete.
     */
    public UiPatch refreshTools() {
        var table = new ToolTableComponent(agent, json).asksByDefault(asksByDefault);
        return patch(UiPatch.Operation.replace(table.id(), table.render()));
    }
}
