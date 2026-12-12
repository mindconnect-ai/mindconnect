package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.admin.branding.BrandedShell;
import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;

/**
 * Admin shell: the addresses a browser enters by, the root that leads to the chat, the admin root
 * that leads to the agents and the sign-in page in the branding of the host.
 */
@UiEndpoint(name = "Entry", value = "/", routes = "ai.mindconnect.agent.admin.ui.route")
public class EntryUiService {

    public static final String CHAT = "/chat";
    public static final String LOGIN = "/login";

    private final BrandedShell shell;

    public EntryUiService(BrandedShell shell) {
        this.shell = shell;
    }

    @UiGet
    public UiResponse root() {
        return UiResponse.navigate(CHAT);
    }

    @UiGet("/admin")
    public UiResponse admin() {
        return UiResponse.navigate(AgentListPage.NAVIGATE);
    }

    @UiGet(LOGIN)
    public UiResponse login(UiRequest request) {
        return UiResponse.html(shell.login(request.host()));
    }

    @UiGet("/login.html")
    public UiResponse loginPage(UiRequest request) {
        return login(request);
    }

    @UiGet("/auth/callback")
    public UiResponse authCallback(UiRequest request) {
        return UiResponse.html(shell.index(request.host()));
    }
}
