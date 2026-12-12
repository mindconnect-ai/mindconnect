package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.page.ProfilePage;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.in.ApiTokenService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The profile's API tokens: a token's secret is shown exactly once, never listed, and a user revokes only their own
 * tokens — a token id of somebody else is answered like a missing one, as the token service answers it.
 */
@UiEndpoint(name = "ApiToken", value = ApiTokenUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class ApiTokenUiService {

    public static final String API = ProfileUiService.API + "/tokens";
    static final String CREATE_DIALOG_ID = "api-token-create-dialog";
    static final String SECRET_DIALOG_ID = "api-token-secret-dialog";

    private static final Duration DEFAULT_LIFETIME = Duration.ofDays(90);

    private final ApiTokenService apiTokenService;
    /** What a token's lifetime is counted from. */
    private final Clock clock;
    /** Where the example request in the secret dialog points: this installation, as the browser reached it. */
    private final Supplier<String> baseUrl;
    private final boolean authEnabled;

    public ApiTokenUiService(ApiTokenService apiTokenService, Clock clock, Supplier<String> baseUrl,
                             boolean authEnabled) {
        this.apiTokenService = apiTokenService;
        this.clock = clock;
        this.baseUrl = baseUrl;
        this.authEnabled = authEnabled;
    }

    /** The user's tokens, as the profile lists them. */
    public List<ApiToken> list(UserId user) {
        return apiTokenService.list(user);
    }

    /** Whether a token protects anything here: without authentication the API answers everybody. */
    public boolean authEnabled() {
        return authEnabled;
    }

    @UiGet("/new")
    public UiPatch newToken() {
        return dialog(CREATE_DIALOG_ID, "New API token", ProfilePage.newTokenForm(null));
    }

    /** Swaps the form dialog for the one that shows the secret; a refused name or expiry keeps the form open. */
    @UiPost
    public UiPatch create(@UiValue UserId me, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        ApiTokenService.Issued issued;
        try {
            issued = apiTokenService.issue(me, body.str("name"), expiry(body.str("expiresIn")));
        } catch (IllegalArgumentException e) {
            return dialog(CREATE_DIALOG_ID, "New API token", ProfilePage.newTokenForm(e.getMessage()));
        }
        return dialog(SECRET_DIALOG_ID, "API token \"" + issued.token().name() + "\" created",
                        ProfilePage.secretView(issued.secret(), baseUrl.get(), authEnabled))
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.TOKENS_ID, ProfilePage.tokenTable(apiTokenService.list(me))));
    }

    @UiPost("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.remove(SECRET_DIALOG_ID));
    }

    @UiDelete("/{id}")
    public UiPatch revoke(@UiValue UserId me, String id) {
        boolean revoked;
        try {
            revoked = apiTokenService.revoke(me, ApiTokenId.of(id));
        } catch (IllegalArgumentException e) {
            revoked = false;
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.TOKENS_ID, ProfilePage.tokenTable(apiTokenService.list(me))))
                .toast(revoked
                        ? UiToast.success("Programs using it can no longer sign in.").title("Token revoked")
                        : UiToast.error("There is no such token of yours.").title("Nothing revoked"));
    }

    /** {@code never} → no expiry; a number of days; anything else → the default lifetime. */
    Instant expiry(String choice) {
        if ("never".equals(choice)) {
            return null;
        }
        Duration lifetime = DEFAULT_LIFETIME;
        try {
            int days = Integer.parseInt(choice);
            if (days > 0) {
                lifetime = Duration.ofDays(days);
            }
        } catch (NumberFormatException ignored) {
        }
        return clock.instant().plus(lifetime);
    }

    private static UiPatch dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(id))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
