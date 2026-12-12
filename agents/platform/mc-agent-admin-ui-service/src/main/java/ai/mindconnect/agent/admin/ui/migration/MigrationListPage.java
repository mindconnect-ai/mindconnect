package ai.mindconnect.agent.admin.ui.migration;

import ai.mindconnect.agent.management.initialdata.MigrationService.PendingMigration;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;

/** Pending-migrations review page at {@code /admin/migrations}. */
public final class MigrationListPage {

    public static final String NAVIGATE = "/admin/migrations";

    private final List<PendingMigration> pending;

    public MigrationListPage(List<PendingMigration> pending) {
        this.pending = pending;
    }

    public UiPage render() {
        return UiPage.of(NAVIGATE,
                new MigrationListComponent(pending).render());
    }
}
