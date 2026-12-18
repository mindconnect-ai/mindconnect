package ai.mindconnect.agent.admin.ui.initialdata;

import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;

/** Initial data updates screen: the review page at /admin/initial-data-updates. */
public final class InitialDataUpdateListPage {

    public static final String NAVIGATE = "/admin/initial-data-updates";

    private final List<InitialDataUpdate> pending;

    public InitialDataUpdateListPage(List<InitialDataUpdate> pending) {
        this.pending = pending;
    }

    public UiPage render() {
        return UiPage.of(NAVIGATE,
                new InitialDataUpdateListComponent(pending).render());
    }
}
