package ai.mindconnect.agent.admin.ui.initialdata;

import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Initial data updates screen: the endpoints that review and apply bundled initial data that is new or
 * differs from what is stored.
 */
@UiEndpoint(name = "InitialDataUpdate", value = InitialDataUpdateUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class InitialDataUpdateUiService {

    public static final String API = "/admin/initial-data-updates";

    private final InitialDataUpdateService initialDataUpdateService;

    public InitialDataUpdateUiService(InitialDataUpdateService initialDataUpdateService) {
        this.initialDataUpdateService = initialDataUpdateService;
    }

    @UiGet
    public UiPage list() {
        return new InitialDataUpdateListPage(initialDataUpdateService.pending()).render();
    }

    @UiPost("/apply")
    public UiPatch apply(@UiQuery(required = true) String id) {
        InitialDataUpdate applied = pendingOrNull(id);
        if (applied == null) return refreshed();
        initialDataUpdateService.apply(id);
        return new InitialDataUpdateListComponent(initialDataUpdateService.pending())
                .afterApply(applied, "Applied '" + applied.name() + "'");
    }

    @UiPost("/apply-field")
    public UiPatch applyField(@UiQuery(required = true) String id, @UiQuery(required = true) String field) {
        InitialDataUpdate applied = pendingOrNull(id);
        if (applied == null) return refreshed();
        initialDataUpdateService.applyField(id, field);
        return new InitialDataUpdateListComponent(initialDataUpdateService.pending())
                .afterApply(applied, "Applied '" + field + "' of '" + applied.name() + "'");
    }

    @UiPost("/apply-all")
    public UiPatch applyAll() {
        initialDataUpdateService.applyAll();
        return refreshed();
    }

    private InitialDataUpdate pendingOrNull(String id) {
        return initialDataUpdateService.pending().stream()
                .filter(p -> p.id().equals(id))
                .findFirst()
                .orElse(null);
    }

    private UiPatch refreshed() {
        var list = new InitialDataUpdateListComponent(initialDataUpdateService.pending());
        return UiPatch.of().patch(UiPatch.Operation.replace(list.id(), list.render()));
    }
}
