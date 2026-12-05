package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.adminui.ui.controller.AgentToolPickerUiController;
import ai.mindconnect.adminui.ui.controller.AgentToolUiController;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiTable;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The tools of an agent as a table.
 */
public final class ToolTableComponent implements UiComponent {

    private final ManagedAgent agent;
    private final ToolBindingId selectedToolId;
    private final ObjectMapper mapper;
    private Predicate<String> asksByDefault = name -> false;
    private Function<ToolBinding, String> availability = tool -> "";

    public ToolTableComponent(ManagedAgent agent, ObjectMapper json) {
        this(agent, null, json);
    }

    public ToolTableComponent(ManagedAgent agent, ToolBindingId selectedToolId, ObjectMapper json) {
        this.agent = agent;
        this.selectedToolId = selectedToolId;
        this.mapper = json;
    }

    /**
     * Which tools ask before every call unless a rule allows them ({@code Tool.needsApproval()}): shown
     * beside the agent's own flag, so a tool that asks is not shown as one that runs unasked.
     */
    public ToolTableComponent asksByDefault(Predicate<String> toolName) {
        this.asksByDefault = toolName;
        return this;
    }

    /** Whether each tool is there in this installation: blank, or a marker such as "missing" or "switched off". */
    public ToolTableComponent availability(Function<ToolBinding, String> tool) {
        this.availability = tool;
        return this;
    }

    @Override
    public String id() {
        return "tool-table-" + agent.id().value();
    }

    @Override
    public UiTable render() {
        var table = UiTable.of(id(), "Tools").stackOnMobile(true)
                .action(UiAction.primary("choose-tools", "Choose tools").icon("wrench")
                        .onClick(trigger(on(AgentToolPickerUiController.class).toolPickerDialog(agent.id().value(), null))))
                .action(UiAction.secondary("add-tool", "Add custom tool…").icon("add")
                        .onClick(trigger(on(AgentToolUiController.class).newToolForm(agent.id().value()))))
                .action(UiAction.secondary("add-tools", "Add a group…").icon("add")
                        .onClick(trigger(on(AgentToolUiController.class).newToolBundleForm(agent.id().value()))))
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("availability", "Availability"))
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
                "availability", availability.apply(t),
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
