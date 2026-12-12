package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.admin.ui.route.ProfileRoutes;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.common.EnvironmentVariableComponent;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;

import java.time.ZoneId;
import java.util.Map;

/**
 * The signed-in user's profile page — account, namespaces, variables, connections, tools, memory, API tokens — and
 * what the user sets on it for themselves: their time zone and their own variables. Each tab is drawn by the UI
 * service of its part; the tokens are {@link ApiTokenUiService}'s, the namespaces
 * {@link ProfileNamespaceUiService}'s.
 */
@UiEndpoint(name = "Profile", value = ProfileUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class ProfileUiService {

    public static final String API = "/admin/api/profile";
    public static final String SIGN_IN_NAME = "signInName";
    public static final String SIGN_IN_EMAIL = "signInEmail";
    static final String ENVIRONMENT_DIALOG_ID = "profile-environment-dialog";
    static final String ENVIRONMENT_FORM_ID = "profile-environment-form";

    private final UserService userService;
    private final NamespaceOffer offer;
    private final ApiTokenUiService apiTokenUiService;
    private final ConnectionUiService connectionUiService;
    private final UserToolUiService userToolUiService;
    private final UserMemoryUiService userMemoryUiService;
    private final UserTimeZone userTimeZone;

    public ProfileUiService(UserService userService, NamespaceOffer offer, ApiTokenUiService apiTokenUiService,
                            ConnectionUiService connectionUiService, UserToolUiService userToolUiService,
                            UserMemoryUiService userMemoryUiService, UserTimeZone userTimeZone) {
        this.userService = userService;
        this.offer = offer;
        this.apiTokenUiService = apiTokenUiService;
        this.connectionUiService = connectionUiService;
        this.userToolUiService = userToolUiService;
        this.userMemoryUiService = userMemoryUiService;
        this.userTimeZone = userTimeZone;
    }

    @UiGet
    public UiPage page(@UiValue UserId id, @UiValue(SIGN_IN_NAME) String displayName,
                       @UiValue(SIGN_IN_EMAIL) String email, @UiQuery String section, @UiQuery String connected) {
        NamespaceService namespaceService = offer.namespaceService();
        UiPage page = new ProfilePage(
                new ProfilePage.Account(id, namespaceService.actor(id), userService.findUser(id).orElse(null),
                        displayName, email, apiTokenUiService.list(id), apiTokenUiService.authEnabled()),
                new ProfilePage.NamespaceChoice(offer.servedFor(id), namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen(), offer.current()),
                new ProfilePage.ToolSetup(connectionUiService.cards(id), connectionUiService.available(),
                        userToolUiService.rows(id), userToolUiService.catalogue(), userToolUiService.available()))
                .timeZone(userTimeZone.zoneOf(id))
                .memoryTab(userMemoryUiService.tab(id).orElse(null))
                .section(section)
                .render();
        return connected == null || connected.isBlank() ? page : page.toast(UiToast.info(connected).title("Connections"));
    }

    @UiPost("/time-zone")
    public UiPatch saveTimeZone(@UiValue UserId id, Map<String, Object> raw) {
        String wanted = new FormBody(raw).str("timeZone");
        User updated;
        try {
            if (wanted == null || wanted.isBlank()) {
                throw new IllegalArgumentException("Choose a time zone, such as Europe/Zurich.");
            }
            updated = userService.setTimeZone(id, wanted);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().patch(UiPatch.Operation.replace(ProfilePage.TIME_ZONE_FORM_ID,
                    ProfilePage.timeZoneForm(userService.timeZone(id).orElse(null), userTimeZone.zoneOf(id),
                            e.getMessage())));
        }
        ZoneId zone = userTimeZone.zoneOf(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.TIME_ZONE_FORM_ID,
                        ProfilePage.timeZoneForm(updated.timeZone(), zone, null)))
                .toast(UiToast.success("Your agents now read and show times in " + zone.getId() + ".")
                        .title("Time zone saved"));
    }

    @UiGet("/environment/new")
    public UiPatch newVariable() {
        return variableDialog(null);
    }

    @UiPost("/environment")
    public UiPatch addVariable(@UiValue UserId id, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String name = EnvironmentVariableComponent.submittedName(body);
        User updated;
        try {
            updated = userService.putVariable(id, name, body.str("value"));
        } catch (IllegalArgumentException e) {
            return variableDialog(e.getMessage());
        }
        return EnvironmentVariableComponent.saved(ENVIRONMENT_DIALOG_ID, ProfilePage.ENVIRONMENT_ID,
                ProfilePage.environment(updated.environment()),
                "Configs referring to ${" + name + "} now use your value.");
    }

    @UiDelete("/environment/{name}")
    public UiPatch removeVariable(@UiValue UserId id, String name) {
        if (!userService.removeVariable(id, name)) {
            return EnvironmentVariableComponent.nothingRemoved("You have no variable called " + name + ".");
        }
        return EnvironmentVariableComponent.removed(ProfilePage.ENVIRONMENT_ID,
                ProfilePage.environment(userService.environment(id)),
                "Configs referring to ${" + name + "} fall back to the namespace's or the server's value.");
    }

    private static UiPatch variableDialog(String error) {
        return EnvironmentVariableComponent.addDialog(ENVIRONMENT_DIALOG_ID, ENVIRONMENT_FORM_ID, "Add variable",
                ProfileRoutes.addVariable(ENVIRONMENT_FORM_ID), error);
    }
}
