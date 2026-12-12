package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.admin.ui.common.CollapsibleGroup;
import ai.mindconnect.agent.admin.ui.route.AgentRoutes;
import ai.mindconnect.agent.admin.ui.session.SessionTableComponent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Agent detail page with the Details / Tools / Sessions (and Memory) tabs.
 * {@code initialSection} and {@code selectedRowId} return the user to the row
 * they just touched after an add, edit or copy.
 */
final class AgentDetailPage {

    private final ManagedAgent agent;
    private final AgentDefinition definition;
    private final String userId;
    private final SessionManagement sessionManagement;
    private final String initialSection;
    private final String selectedRowId;
    private final ObjectMapper json;
    private UiNode memoryTab;
    private Predicate<String> asksByDefault = name -> false;
    private Function<ToolBinding, String> availability = tool -> "";

    public AgentDetailPage(ManagedAgent agent, String userId, SessionManagement sessionManagement,
                           String initialSection, String selectedRowId, ObjectMapper json) {
        this.agent = agent;
        this.definition = agent.definition();
        this.userId = userId;
        this.sessionManagement = sessionManagement;
        this.initialSection = initialSection;
        this.selectedRowId = selectedRowId;
        this.json = json;
    }

    /** Which tools ask by default, for the Tools tab ({@link ToolTableComponent#asksByDefault}). */
    public AgentDetailPage asksByDefault(Predicate<String> toolName) {
        this.asksByDefault = toolName;
        return this;
    }

    /** Whether each tool is there in this installation, for the Tools tab ({@link ToolTableComponent#availability}). */
    public AgentDetailPage availability(Function<ToolBinding, String> tool) {
        this.availability = tool;
        return this;
    }

    /** The "Memory" tab; {@code null} leaves it out. */
    public AgentDetailPage memoryTab(UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    public UiPage render() {
        return UiPage.of("/admin/agents/" + agent.id().value(), content(initialSection, selectedRowId));
    }

    /** After a session delete, so the row disappears without re-fetching the whole page. */
    public UiPatch refreshSessions() {
        var table = new SessionTableComponent(agent.id(), userId, sessionManagement);
        return UiPatch.of().patch(UiPatch.Operation.replace(table.id(), table.render()));
    }

    /**
     * After the tools changed in place: the tabs redrawn on the Tools tab, since its label counts
     * them and a tab label is no node a patch can reach on its own.
     */
    public UiPatch refreshTools() {
        var page = content("tools", null);
        return UiPatch.of().patch(UiPatch.Operation.replace(page.getId(), page));
    }

    private UiNode content(String section, String row) {
        String id = "agent-section-" + agent.id().value();
        ToolBindingId selectedToolId = "tools".equals(section) && isIdValue(row) ? ToolBindingId.of(row) : null;
        SessionId selectedSessId = "sessions".equals(section) && isIdValue(row) ? SessionId.of(row) : null;

        var toolTable = new ToolTableComponent(agent, selectedToolId, json).asksByDefault(asksByDefault)
                .availability(availability).render();
        var sessionTable = new SessionTableComponent(agent.id(), userId, sessionManagement, selectedSessId).render();
        var header = UiList.of(id + "-header", definition.name()).icon(AgentSetting.icon(agent));

        var tabs = UiSection.of(id, null)
                .section("details", "Details", buildDetailsTab())
                .section("tools", "Tools (" + definition.tools().size() + ")", toolTable)
                .section("sessions", "Sessions", sessionTable);
        if (memoryTab != null) tabs.section("memory", "Memory", memoryTab);
        if (section != null) tabs.initialSection(section);

        return UiStack.of(id + "-page").child(header).child(tabs);
    }

    private UiDetail buildDetailsTab() {
        return UiDetail.of("agent-detail-" + agent.id().value(), definition.name())
                .field(UiField.text("name", "Name", definition.name()))
                .field(UiField.text("description", "Description", definition.description()))
                // Capitalised like the list heading; the edit form shows the stored machine name.
                .field(UiField.text("group", "Group",
                        CollapsibleGroup.displayGroup(AgentSetting.group(agent))))
                // The name only: the header above already shows the symbol.
                .field(UiField.text("icon", "Icon", AgentSetting.icon(agent)))
                .field(UiField.text("subAgents", "Sub-agents", subAgentsSummary()))
                .field(UiField.text(AgentMetadata.CALLABLE, "Callable by other agents",
                        AgentMetadata.callable(definition) ? "yes" : "no"))
                .field(UiField.text("skills", "Skills", skillsSummary()))
                .field(UiField.text("llmConfigName", "LLM Config", definition.modelSettings().model()))
                .field(UiField.text("status", "Status",
                        agent.status() != null ? agent.status().name() : null))
                .field(UiField.number("maxIterations", "Max Iterations", definition.maxRounds()))
                .field(UiField.text("memory", "Memory", memorySummary()))
                .action(UiAction.primary("edit", "Edit").icon("edit")
                        .onClick(AgentRoutes.editForm(agent.id().value())))
                .action(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete agent '" + definition.name() + "'?")
                        .onClick(AgentRoutes.delete(agent.id().value())));
    }

    /** Which skills the agent may load: none, all, or the ones named. */
    private String skillsSummary() {
        return switch (AgentSetting.skillsMode(definition)) {
            case AgentSetting.NONE -> "none";
            case AgentSetting.ALL -> "all skills";
            default -> String.join(", ", definition.skills().orElse(List.of()));
        };
    }

    /** The agents it may call, or the word for having none — which means no other agent. */
    private String subAgentsSummary() {
        var subAgents = definition.subAgents();
        return subAgents.isEmpty() ? "none" : String.join(", ", subAgents);
    }

    /** The strategy the agent names, or the one an agent that names none gets. */
    private String memorySummary() {
        return definition.metadata().get(MemoryPlugin.MEMORY) instanceof java.util.Map<?, ?> memory
                && memory.get("strategy") != null ? String.valueOf(memory.get("strategy")) : "compact (default)";
    }

    /** Whether a deep-linked row is a well-formed id value; anything else selects nothing. */
    private static boolean isIdValue(String s) {
        return s != null && EntityId.VALUE.matcher(s).matches();
    }
}
