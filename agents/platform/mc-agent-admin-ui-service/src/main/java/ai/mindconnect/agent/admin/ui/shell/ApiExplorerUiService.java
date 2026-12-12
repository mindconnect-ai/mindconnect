package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.model.UiIFrame;
import ai.mindconnect.ui.model.UiPage;

/**
 * Admin shell, "API" section: the runtime's REST API in the bundled Swagger UI, embedded in the
 * admin shell.
 */
@UiEndpoint(name = "ApiExplorer", value = ApiExplorerUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class ApiExplorerUiService {

    public static final String API = "/admin/api/api-explorer";

    @UiGet
    public UiPage view() {
        UiIFrame frame = UiIFrame.of("api-explorer", "/swagger-ui/index.html")
                .title("REST API explorer");
        frame.withCssClass("app-fill-frame");
        return UiPage.of("/admin/api-explorer", frame);
    }
}
