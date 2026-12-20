package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.ui.route.AgentToolTestRoutes;
import ai.mindconnect.agent.admin.ui.route.AgentToolRoutes;
import ai.mindconnect.agent.admin.ui.tool.ToolSchemaTableComponent;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.management.domain.ManagedAgent;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;


/**
 * Agent screens, Tools tab: the read-only page of one tool binding, with its parameters where the
 * registry resolves the tool.
 */
public final class ToolDetailPage {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final ObjectMapper mapper;

    public ToolDetailPage(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, ObjectMapper json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.mapper = json;
    }

    private String id() {
        return "tool-detail-" + ToolBindingId.ofOrRandom(tool).value();
    }

    public UiPage render() {
        return UiPage.of(AgentListPage.NAVIGATE + "/" + agent.id().value() + "/tools/" + ToolBindingId.ofOrRandom(tool).value(),
                content());
    }

    private UiNode content() {
        String overridesJson = "";
        if (tool.overrides() != null && !tool.overrides().isEmpty()) {
            try { overridesJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(tool.overrides()); }
            catch (JsonProcessingException ignored) {}
        }

        Object schema = null;
        var resolved = toolRegistry.resolve(ToolRequest.of(tool));
        if (resolved.isPresent()) {
            schema = resolved.get().definition().parametersSchema();
        } else {
            schema = SubAgentPlugin.catalogued().stream()
                    .filter(d -> d.name().equals(tool.toolName()))
                    .map(d -> (Object) d.parametersSchema())
                    .findFirst().orElse(null);
        }
        var detail = UiDetail.of(id(), tool.name())
                .field(UiField.text("name",        "Name",        tool.name()))
                .field(UiField.text("description", "Description", tool.description().orElse(null)))
                .field(UiField.textarea("overrides", "Overrides (JSON)", overridesJson))
                .action(UiAction.primary("edit", "Edit").icon("edit")
                        .onClick(AgentToolRoutes.editToolForm(agent.id().value(), ToolBindingId.ofOrRandom(tool).value())))
                .action(UiAction.secondary("test", "Test").icon("flash")
                        .onClick(AgentToolTestRoutes.testDialog(agent.id().value(), ToolBindingId.ofOrRandom(tool).value())))
                .link(UiLink.of("back",
                        AgentListPage.NAVIGATE + "/" + agent.id().value() + "?section=tools&row="
                                + ToolBindingId.ofOrRandom(tool).value(),
                        "← Back to Agent"));

        UiNode schemaTable = ToolSchemaTableComponent.render(id() + "-schema", schema);
        UiNode overridesTable = ToolSchemaTableComponent.render(id() + "-ov-schema",
                toolRegistry.overridesSchema(tool.name()).map(Schema::toMap).orElse(Map.of()), "Config Overrides");
        if (schemaTable == null && overridesTable == null) {
            return detail;
        }
        UiStack stack = UiStack.of(id() + "-wrap").gap(16).child(detail);
        if (schemaTable != null) stack.child(schemaTable);
        if (overridesTable != null) stack.child(overridesTable);
        return stack;
    }
}
