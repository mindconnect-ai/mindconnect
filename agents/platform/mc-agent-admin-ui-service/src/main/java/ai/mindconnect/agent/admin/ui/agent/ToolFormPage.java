package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.ui.common.CollapsibleGroup;
import ai.mindconnect.agent.admin.ui.route.AgentToolRoutes;
import ai.mindconnect.agent.admin.ui.tool.ToolSchemaTableComponent;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Create/edit form for an agent's tool binding, offering the names the
 * {@link ToolRegistry} knows. A {@code (custom name)} option allows a tool not
 * yet on the classpath.
 */
public final class ToolFormPage {

    private final ManagedAgent agent;
    private final ToolBinding tool;
    private final ToolRegistry toolRegistry;
    private final Set<String> derived;
    private final ObjectMapper mapper;

    /**
     * Pass {@code null} as {@code tool} for the new-tool form; {@code derived} are the tools the session's
     * plugins offer by themselves.
     */
    public ToolFormPage(ManagedAgent agent, ToolBinding tool, ToolRegistry toolRegistry, Set<String> derived,
                             ObjectMapper json) {
        this.agent = agent;
        this.tool = tool;
        this.toolRegistry = toolRegistry;
        this.derived = derived;
        this.mapper = json;
    }

    private String id() {
        return tool == null ? "tool-new-" + agent.id().value() : "tool-" + ToolBindingId.ofOrRandom(tool).value();
    }

    public UiPage render() {
        return UiPage.of(tool == null
                ? "/admin/agents/" + agent.id().value() + "/tools/new"
                : "/admin/agents/" + agent.id().value() + "/tools/" + ToolBindingId.ofOrRandom(tool).value() + "/edit", content());
    }

    private UiNode content() {
        boolean isNew = tool == null;

        // run_agent / run_agents come from the sub-agent plugin, not the registry — also under an alias.
        Map<String, ToolDefinition> inlineDefs = new LinkedHashMap<>();
        for (var def : SubAgentPlugin.catalogued()) {
            inlineDefs.put(def.name(), def);
        }

        // A stored name the registry no longer knows is still offered, so the row stays editable.
        java.util.SortedMap<String, java.util.SortedSet<String>> byGroup = new java.util.TreeMap<>();
        // Without the derived tools: the plugins offer them anyway; one is shaped under "(custom name)".
        toolRegistry.toolNamesByGroup().forEach((g, names) -> names.stream()
                .filter(n -> !derived.contains(n))
                .forEach(n -> byGroup.computeIfAbsent(g, k -> new java.util.TreeSet<>()).add(n)));
        List<UiField.Option> builtinOptions = new ArrayList<>();
        LinkedHashSet<String> registered = new LinkedHashSet<>();
        byGroup.forEach((g, names) -> {
            String label = CollapsibleGroup.displayGroup(g);
            for (String n : names) {
                builtinOptions.add(UiField.Option.of(n, label + " · " + n));
                registered.add(n);
            }
        });
        if (!isNew && tool.name() != null && !registered.contains(tool.name())) {
            builtinOptions.add(UiField.Option.of(tool.name(), tool.name() + " (unregistered)"));
        }
        builtinOptions.add(UiField.Option.of("custom", "(custom name)"));

        String overridesJson = "{}";
        if (!isNew && tool.overrides() != null && !tool.overrides().isEmpty()) {
            try {
                overridesJson = mapper.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(tool.overrides());
            } catch (JsonProcessingException ignored) {}
        }

        Object schema = null;
        boolean asksByDefault = false;
        if (!isNew) {
            var resolved = toolRegistry.resolve(tool, Optional.empty());
            if (resolved.isPresent()) {
                schema = resolved.get().definition().parametersSchema();
                asksByDefault = resolved.get().needsApproval();
            } else if (inlineDefs.containsKey(tool.toolName())) {
                schema = inlineDefs.get(tool.toolName()).parametersSchema();
            }
        }

        var form = UiForm.of(id(), isNew ? "Add Tool" : "Edit Tool: " + tool.name())
                .field(UiField.select("builtinName", "Tool",
                        isNew ? null : tool.name(), builtinOptions)
                        .asEditable()
                        .hint("Select a registered tool, or choose '(custom name)' and fill Name below"))
                .field(UiField.text("name", "Name (custom)",
                        isNew ? null : tool.name())
                        .asEditable()
                        .hint("Leave blank to use the selected name — or type a different one to "
                                + "expose the selected tool under YOUR name (e.g. search_project_docs "
                                + "for a pinned vector_search); the LLM sees only your name"))
                .field(UiField.text("description", "Description",
                        isNew ? null : tool.description().orElse(null))
                        .asEditable())
                .field(UiField.textarea("overrides", "Overrides (JSON)",
                        overridesJson)
                        .asEditable()
                        .hint("JSON object. Tool config, e.g. {\"baseDir\":\"/tmp\"} (file tools) or "
                                + "{\"network\":\"bridge\"} (code_execute). "
                                + "{\"params\":{...}} pins tool parameters: pinned values are hidden "
                                + "from the LLM and always enforced, e.g. {\"params\":{\"language\":\"python\"}}"))
                .field(UiField.bool("deferred", "Deferred (via tool search only)",
                        !isNew && tool.deferred())
                        .asEditable()
                        .hint("Deferred tools are not offered to the LLM up front — the agent finds "
                                + "them with tool_search, which it gets as soon as one tool is deferred. "
                                + "Keeps large tool sets out of the context until needed"))
                .field(UiField.bool("needsApproval", "Needs approval",
                        !isNew && tool.needsApproval())
                        .asEditable()
                        .hint((asksByDefault ? "This tool asks by default: it changes things, so a call waits "
                                + "for approval unless a permission rule allows it. " : "")
                                + "A human must approve every call of this tool before it runs — the "
                                + "chat shows an approval card with the concrete arguments. "
                                + "'Allow for this session' silences further asking per session"))
                .field(UiField.number("maxResultChars", "Max result chars",
                        isNew || tool.maxResultChars().isEmpty() ? null : tool.maxResultChars().getAsInt())
                        .asEditable()
                        .hint("How many characters of this tool's result the model is shown at a "
                                + "time, in place of the agent's own limit. A longer result ends "
                                + "with a line saying how to read on with fetch_tool_result; "
                                + "nothing is lost. Leave blank for the agent's limit"));

        String backHref = "/admin/agents/" + agent.id().value() + "?section=tools"
                + (isNew ? "" : "&row=" + ToolBindingId.ofOrRandom(tool).value());

        form.action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew
                                ? AgentToolRoutes.addTool(id(), agent.id().value())
                                : AgentToolRoutes.updateTool(id(), agent.id().value(), ToolBindingId.ofOrRandom(tool).value())))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .dispatch("GET", backHref))
                .link(UiLink.of("back", backHref, "← Back to Agent"));

        // The form keeps the component id: the Save trigger collects its payload from that node.
        UiNode schemaTable = ToolSchemaTableComponent.render(id() + "-schema", schema);
        UiNode overridesTable = isNew ? null : ToolSchemaTableComponent.render(id() + "-ov-schema",
                toolRegistry.overridesSchema(tool.name()), "Config Overrides");
        if (schemaTable == null && overridesTable == null) {
            return form;
        }
        UiStack stack = UiStack.of(id() + "-wrap").gap(16).child(form);
        if (schemaTable != null) stack.child(schemaTable);
        if (overridesTable != null) stack.child(overridesTable);
        return stack;
    }
}
