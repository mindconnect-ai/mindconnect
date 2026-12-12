package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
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
    static final String ENVIRONMENT_DIALOG_ID = "profile-environment-dialog";

    private final UserService userService;
    private final NamespaceOffer offer;
    private final ApiTokenUiService apiTokenUiService;
    private final ConnectionUiService connectionUiService;
    private final UserToolUiService userToolUiService;
    private final UserMemoryUiService userMemoryUiService;
    /** Whose zone is what — the users' own, else the installation's ({@code mindconnect.time-zone}). */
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

    /**
     * @param displayName the name the sign-in gave; null without one
     * @param email       the address the sign-in gave; null without one
     * @param section     the tab to open, {@code connections} for one; null for the first
     * @param connected   what a sign-in at a provider came back with, shown as a toast; null for none
     */
    public UiPage page(UserId id, String displayName, String email, String section, String connected) {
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

    /** Takes effect on the agents' next tool call and prompt. */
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
        return dialog("Add variable", ProfilePage.environmentForm(null));
    }

    /** Replaces the value of a variable with that name; a refused name keeps the dialog open with the reason. */
    @UiPost("/environment")
    public UiPatch addVariable(@UiValue UserId id, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").strip();
        User updated;
        try {
            updated = userService.putVariable(id, name, body.str("value"));
        } catch (IllegalArgumentException e) {
            return dialog("Add variable", ProfilePage.environmentForm(e.getMessage()));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.ENVIRONMENT_ID, ProfilePage.environment(updated.environment())))
                .toast(UiToast.success("Configs referring to ${" + name + "} now use your value.").title("Variable saved"));
    }

    @UiDelete("/environment/{name}")
    public UiPatch removeVariable(@UiValue UserId id, String name) {
        boolean removed = userService.removeVariable(id, name);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.ENVIRONMENT_ID, ProfilePage.environment(userService.environment(id))))
                .toast(removed
                        ? UiToast.success("Configs referring to ${" + name
                                + "} fall back to the namespace's or the server's value.").title("Variable removed")
                        : UiToast.error("You have no variable called " + name + ".").title("Nothing removed"));
    }

    @UiPost("/environment/dialog/close")
    public UiPatch closeVariableDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID));
    }

    private static UiPatch dialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(ENVIRONMENT_DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
