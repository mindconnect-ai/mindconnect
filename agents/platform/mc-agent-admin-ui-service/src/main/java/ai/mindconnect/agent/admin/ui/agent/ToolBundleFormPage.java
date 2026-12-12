package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.admin.ui.common.AdminPage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.ui.model.UiPage;

/** The "add a group of tools" form of an agent. */
final class ToolBundleFormPage extends AdminPage {

    private final ManagedAgent agent;
    private final ToolBundles bundles;

    public ToolBundleFormPage(ManagedAgent agent, ToolBundles bundles) {
        this.agent = agent;
        this.bundles = bundles;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/agents/" + agent.id().value() + "/tools/new-group",
                new ToolBundleFormComponent(agent, bundles).render());
    }
}
