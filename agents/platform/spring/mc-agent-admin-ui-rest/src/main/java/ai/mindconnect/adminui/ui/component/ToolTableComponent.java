package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.adminui.ui.controller.AgentToolUiController;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiTable;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.function.Predicate;

/**
 * Tabular view of an agent's tools. Each row has View / Edit / Delete
 * actions targeting {@code /admin/api/agents/{agentId}/tools/{toolId}}
 * (the {@code {id}} placeholder is substituted by the renderer per
 * row). Header has an "Add Tool" action.
 */
public final class ToolTableComponent implements UiComponent {

    private final ManagedAgent agent;
    private final ToolBindingId selectedToolId;
    private final ObjectMapper mapper;
    private Predicate<String> asksByDefault = name -> false;

    public ToolTableComponent(ManagedAgent agent, JsonMapperFactory json) {
        this(agent, null, json);
    }

    public ToolTableComponent(ManagedAgent agent, ToolBindingId selectedToolId, JsonMapperFactory json) {
        this.agent = agent;
        this.selectedToolId = selectedToolId;
        this.mapper = json.create();
    }

    /**
     * Which tools ask before every call unless a rule allows them ({@code Tool.needsApproval()}): shown
     * beside the agent's own flag, so a tool that asks is not shown as one that runs unasked.
     */
    public ToolTableComponent asksByDefault(Predicate<String> toolName) {
        this.asksByDefault = toolName;
        return this;
    }

    @Override
    public String id() {
        return "tool-table-" + agent.id().value();
    }

    @Override
    public UiTable render() {
        var table = UiTable.of(id(), "Tools").stackOnMobile(true)
                .action(UiAction.primary("add-tool", "Add Tool").icon("add")
                        .onClick(trigger(on(AgentToolUiController.class).newToolForm(agent.id().value()))))
                .action(UiAction.secondary("add-tools", "Add a group…").icon("add")
                        .onClick(trigger(on(AgentToolUiController.class).newToolBundleForm(agent.id().value()))))
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("description", "Description"))
                .column(UiTable.Column.text("overrides", "Overrides"))
                .column(UiTable.Column.text("deferred", "Deferred"))
                .column(UiTable.Column.text("needsApproval", "Approval"))
                .rowAction(UiAction.secondary("view", "View").icon("show")
                        .onClick(trigger(on(AgentToolUiController.class).viewTool(agent.id().value(), ROW_ID.toString()))))
                .rowAction(UiAction.secondary("edit", "Edit").icon("edit")
                        .onClick(trigger(on(AgentToolUiController.class).editToolForm(agent.id().value(), ROW_ID.toString()))))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this tool?")
                        .onClick(trigger(on(AgentToolUiController.class).deleteTool(agent.id().value(), ROW_ID.toString(), null))));

        for (ToolBinding t : AgentSetting.tools(agent)) {
            table.row(Map.of(
                "id",          ToolBindingId.ofOrRandom(t).value(),
                "name",        t.name(),
                "description", t.description().orElse(""),
                "overrides",   overridesSummary(t),
                "deferred",    t.deferred() ? "✓" : "—",
                "needsApproval", t.needsApproval() ? "✓" : asksByDefault.test(t.name()) ? "asks by default" : "—"
            ));
        }
        if (selectedToolId != null) table.selectedRow(selectedToolId.value());
        return table;
    }

    private String overridesSummary(ToolBinding t) {
        if (t.overrides() == null || t.overrides().isEmpty()) return "";
        try { return mapper.writeValueAsString(t.overrides()); }
        catch (JsonProcessingException e) { return "…"; }
    }
}
