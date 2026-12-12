package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.ui.route.AgentToolRoutes;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Adds tools to an agent by the set: a group, a subgroup, everything on one
 * connection, or several single tools at once. Each lands as its own row, so
 * the Tools table's Remove is how one is taken out again.
 */
final class ToolBundleFormPage {

    private final ManagedAgent agent;
    private final ToolBundles bundles;

    public ToolBundleFormPage(ManagedAgent agent, ToolBundles bundles) {
        this.agent = agent;
        this.bundles = bundles;
    }

    private String id() {
        return "tool-bundle-" + agent.id().value();
    }

    public UiPage render() {
        return UiPage.of(AgentListPage.NAVIGATE + "/" + agent.id().value() + "/tools/new-group", content());
    }

    private UiNode content() {
        List<UiField.Option> options = new ArrayList<>();
        bundles.all().forEach(b -> options.add(UiField.Option.of(b.key(), b.label())));
        String backHref = AgentListPage.NAVIGATE + "/" + agent.id().value() + "?section=tools";

        return UiForm.of(id(), "Add a group of tools")
                .field(UiField.multiselect("bundles", "Tools", List.of(), options)
                        .asCheckboxes()
                        .asEditable().asRequired()
                        .hint("A group adds every tool in it; a single tool adds just that one. Tools the "
                                + "agent already has are left as they are. Take single ones out again in "
                                + "the Tools table."))
                .field(UiField.bool("needsApproval", "Needs approval", false).asEditable()
                        .hint("A human must approve every call of these tools before it runs."))
                .field(UiField.bool("deferred", "Deferred (via tool search only)", false).asEditable()
                        .hint("Not offered to the LLM up front — the agent finds them with tool_search."))
                .action(UiAction.primary("save", "Add").icon("add")
                        .onClick(AgentToolRoutes.addToolBundle(id(), agent.id().value())))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel").dispatch("GET", backHref))
                .link(UiLink.of("back", backHref, "← Back to Agent"));
    }
}
