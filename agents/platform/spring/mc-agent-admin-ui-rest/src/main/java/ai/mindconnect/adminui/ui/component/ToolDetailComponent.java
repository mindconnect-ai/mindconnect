package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.adminui.ui.controller.AgentToolUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * Read-only detail view of one agent's tool binding, with its parameters when
 * the {@link ToolRegistry} can resolve the tool.
 */
public final class ToolDetailComponent implements UiComponent {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final ObjectMapper mapper;

    public ToolDetailComponent(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, ObjectMapper json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.mapper = json;
    }

    @Override
    public String id() {
        return "tool-detail-" + ToolBindingId.ofOrRandom(tool).value();
    }

    @Override
    public UiNode render() {
        String overridesJson = "";
        if (tool.overrides() != null && !tool.overrides().isEmpty()) {
            try { overridesJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(tool.overrides()); }
            catch (JsonProcessingException ignored) {}
        }

        // run_agent / run_agents come from the sub-agent plugin, not the registry — also under an alias.
        Object schema = null;
        var resolved = toolRegistry.resolve(tool, Optional.empty());
        if (resolved.isPresent()) {
            schema = resolved.get().definition().parametersSchema();
        } else {
            schema = SubAgentPlugin.catalogued().stream()
                    .filter(d -> d.name().equals(AliasTool.registryName(tool)))
                    .map(d -> (Object) d.parametersSchema())
                    .findFirst().orElse(null);
        }
        var detail = UiDetail.of(id(), tool.name())
                .field(UiField.text("name",        "Name",        tool.name()))
                .field(UiField.text("description", "Description", tool.description().orElse(null)))
                .field(UiField.textarea("overrides", "Overrides (JSON)", overridesJson))
                .action(UiAction.primary("edit", "Edit").icon("edit")
                        .onClick(trigger(on(AgentToolUiController.class).editToolForm(agent.id().value(), ToolBindingId.ofOrRandom(tool).value()))))
                .action(UiAction.secondary("test", "Test").icon("flash")
                        .onClick(trigger(on(AgentToolUiController.class).testToolDialog(agent.id().value(), ToolBindingId.ofOrRandom(tool).value()))))
                .link(UiLink.of("back",
                        "/admin/agents/" + agent.id().value() + "?section=tools&row=" + ToolBindingId.ofOrRandom(tool).value(),
                        "← Back to Agent"));

        // Pinned params are already stripped: these are the parameters the LLM is offered.
        UiNode schemaTable = ToolSchemaTable.render(id() + "-schema", schema);
        UiNode overridesTable = ToolSchemaTable.render(id() + "-ov-schema",
                toolRegistry.overridesSchema(tool.name()), "Config Overrides");
        if (schemaTable == null && overridesTable == null) {
            return detail;
        }
        UiStack stack = UiStack.of(id() + "-wrap").gap(16).child(detail);
        if (schemaTable != null) stack.child(schemaTable);
        if (overridesTable != null) stack.child(overridesTable);
        return stack;
    }
}
