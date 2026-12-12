package ai.mindconnect.agent.admin.ui.tool;

import ai.mindconnect.agent.admin.ui.common.AdminPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;

/** Read-only catalog of all available runtime tools at {@code /admin/tools}. */
final class ToolListPage extends AdminPage {

    private final List<ToolCatalogComponent.Entry> entries;
    private final String query;
    private final List<UiAction> headerActions;

    public ToolListPage(List<ToolCatalogComponent.Entry> entries, String query,
                        List<UiAction> headerActions) {
        this.entries = entries;
        this.query = query;
        this.headerActions = headerActions;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/tools",
                new ToolCatalogComponent(entries, query, headerActions).render());
    }
}
