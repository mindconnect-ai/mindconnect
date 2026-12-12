package ai.mindconnect.agent.admin.ui.migration;

import ai.mindconnect.agent.management.initialdata.MigrationService;
import ai.mindconnect.agent.management.initialdata.MigrationService.PendingMigration;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Migrations screen: the endpoints that review and apply bundled initial data that is new or
 * differs from what is stored.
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
        PendingMigration applied = pendingOrNullWhenStale(id);
        if (applied == null) return refreshed();
        migrationService.apply(id);
        return new MigrationListComponent(migrationService.pending())
                .afterApply(applied, "Applied '" + applied.name() + "'");
    }

    @UiPost("/apply-field")
    public UiPatch applyField(@UiQuery(required = true) String id, @UiQuery(required = true) String field) {
        PendingMigration applied = pendingOrNullWhenStale(id);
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

    private PendingMigration pendingOrNullWhenStale(String id) {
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
