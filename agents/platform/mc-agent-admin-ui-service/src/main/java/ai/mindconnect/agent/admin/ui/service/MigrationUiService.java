package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.service.MigrationService;
import ai.mindconnect.agent.admin.service.MigrationService.PendingMigration;
import ai.mindconnect.agent.admin.ui.component.MigrationListComponent;
import ai.mindconnect.agent.admin.ui.page.MigrationListPage;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * The "Migrations" tab: reviewing and applying bundled initial data that is
 * new or differs from what is stored.
 *
 * <p>The applies answer with a {@link UiPatch}, not the page: the list stays
 * where it is and only the applied item (or field) leaves it.
 */
@UiEndpoint(name = "Migration", value = MigrationUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class MigrationUiService {

    public static final String API = "/admin/api/migrations";

    private final MigrationService migrationService;

    public MigrationUiService(MigrationService migrationService) {
        this.migrationService = migrationService;
    }

    @UiGet
    public UiPage list() {
        return new MigrationListPage(migrationService.pending()).render();
    }

    @UiPost("/apply")
    public UiPatch apply(@UiQuery(required = true) String id) {
        PendingMigration applied = find(id);
        if (applied == null) return refreshed();
        migrationService.apply(id);
        return new MigrationListComponent(migrationService.pending())
                .afterApply(applied, "Applied '" + applied.name() + "'");
    }

    /** Applies one field of a pending migration; the rest of the stored record is kept. */
    @UiPost("/apply-field")
    public UiPatch applyField(@UiQuery(required = true) String id, @UiQuery(required = true) String field) {
        PendingMigration applied = find(id);
        if (applied == null) return refreshed();
        migrationService.applyField(id, field);
        return new MigrationListComponent(migrationService.pending())
                .afterApply(applied, "Applied '" + field + "' of '" + applied.name() + "'");
    }

    @UiPost("/apply-all")
    public UiPatch applyAll() {
        migrationService.applyAll();
        return refreshed();
    }

    /** The pending migration with this id, or null when it is no longer pending (a stale screen). */
    private PendingMigration find(String id) {
        return migrationService.pending().stream()
                .filter(p -> p.id().equals(id))
                .findFirst()
                .orElse(null);
    }

    private UiPatch refreshed() {
        var list = new MigrationListComponent(migrationService.pending());
        return UiPatch.of().patch(UiPatch.Operation.replace(list.id(), list.render()));
    }
}
