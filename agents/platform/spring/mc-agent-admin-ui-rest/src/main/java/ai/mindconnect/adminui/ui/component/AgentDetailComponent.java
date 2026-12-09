package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.loop.domain.ToolBinding;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.adminui.ui.controller.AgentUiController;
import java.util.List;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiSection;

import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.tool.domain.ToolBindingId;

/**
 * Tabbed detail view for a single agent. {@code initialSection} and
 * {@code selectedRowId} return the user to the row they just touched after an
 * add or edit.
 */
public final class AgentDetailComponent implements UiComponent {

    private final ManagedAgent agent;
    private final AgentDefinition definition;
    private final String userId;
    private final SessionManagement sessionManagement;
    private final String initialSection;
    private final String selectedRowId;
    private final ObjectMapper json;
    /** Null leaves the tab out. */
    private UiNode memoryTab;

    public AgentDetailComponent(ManagedAgent agent, String userId,
                                 SessionManagement sessionManagement,
                                 String initialSection, String selectedRowId, ObjectMapper json) {
        this.agent = agent;
        this.definition = agent.definition();
        this.userId = userId;
        this.sessionManagement = sessionManagement;
        this.initialSection = initialSection;
        this.selectedRowId = selectedRowId;
        this.json = json;
    }

    private java.util.function.Predicate<String> asksByDefault = name -> false;

    /** Which tools ask by default, for the Tools tab ({@link ToolTableComponent#asksByDefault}). */
    public AgentDetailComponent asksByDefault(java.util.function.Predicate<String> toolName) {
        this.asksByDefault = toolName;
        return this;
    }

    private java.util.function.Function<ToolBinding, String> availability = tool -> "";

    /** Whether each tool is there in this installation, for the Tools tab ({@link ToolTableComponent#availability}). */
    public AgentDetailComponent availability(java.util.function.Function<ToolBinding, String> tool) {
        this.availability = tool;
        return this;
    }

    /** Adds the "Memory" tab; {@code null} leaves it out. */
    public AgentDetailComponent memoryTab(UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    @Override
    public String id() {
        return "agent-section-" + agent.id().value();
    }

    @Override
    public UiNode render() {
        var details = buildDetailsTab();

        // selectedRow applies only to whichever section it was deep-linked for.
        ToolBindingId selectedToolId = "tools".equals(initialSection) && isIdValue(selectedRowId)
                ? ToolBindingId.of(selectedRowId) : null;
        SessionId selectedSessId = "sessions".equals(initialSection) && isIdValue(selectedRowId)
                ? SessionId.of(selectedRowId) : null;

        var toolTable    = new ToolTableComponent(agent, selectedToolId, json).asksByDefault(asksByDefault)
                .availability(availability).render();
        var sessionTable = new SessionTableComponent(agent.id(), userId,
                sessionManagement, selectedSessId).render();

        // A section title cannot carry an icon: a header-only list does, and the section stays untitled.
        var header = UiList.of(id() + "-header", definition.name()).icon(AgentSetting.icon(agent));

        var section = UiSection.of(id(), null)
                .section("details",  "Details", details)
                .section("tools",    "Tools (" + definition.tools().size() + ")", toolTable)
                .section("sessions", "Sessions", sessionTable);
        if (memoryTab != null) section.section("memory", "Memory", memoryTab);
        if (initialSection != null) section.initialSection(initialSection);

        return UiStack.of(id() + "-page").child(header).child(section);
    }

    private UiDetail buildDetailsTab() {
        return UiDetail.of("agent-detail-" + agent.id().value(), definition.name())
                .field(UiField.text("name", "Name", definition.name()))
                .field(UiField.text("description", "Description", definition.description()))
                // Capitalised like the list heading; the edit form shows the stored machine name.
                .field(UiField.text("group", "Group",
                        ToolCatalogComponent.displayGroup(AgentSetting.group(agent))))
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
                        .onClick(trigger(on(AgentUiController.class).editForm(agent.id().value()))))
                .action(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete agent '" + definition.name() + "'?")
                        .onClick(trigger(on(AgentUiController.class).delete(agent.id().value()))));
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
