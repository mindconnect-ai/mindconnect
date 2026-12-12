package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.admin.setup.ToolConnections;
import ai.mindconnect.agent.admin.setup.UserTools;
import ai.mindconnect.agent.admin.ui.component.ConnectionsComponent;
import ai.mindconnect.agent.admin.ui.page.ProfilePage;
import ai.mindconnect.agent.admin.ui.service.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.service.UserToolUiService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The signed-in user's profile page: API tokens, namespaces, variables.
 * A token id in a revoke is checked against the owner, and a foreign id is
 * answered like a missing one.
 */
@RestController
@RequestMapping("/admin/api/profile")
public class ProfileUiController {

    static final String CREATE_DIALOG_ID = "api-token-create-dialog";
    static final String SECRET_DIALOG_ID = "api-token-secret-dialog";
    static final String INVITE_DIALOG_ID = "namespace-invite-dialog";
    static final String ENVIRONMENT_DIALOG_ID = "profile-environment-dialog";

    private static final Duration DEFAULT_LIFETIME = Duration.ofDays(90);

    private final ApiTokenService tokens;
    private final UserService userService;
    private final NamespaceService namespaceService;
    private final NamespaceMembers members;
    private final ScopeSupplier scope;
    private final MembershipAnswers.NamespaceOffer offer;
    private final boolean authEnabled;
    /** What the installed tools ask to be connected, and what this user attached; null on a host without tools. */
    private ToolConnections toolConnections;
    /** What this user keeps in their own tool account; null on a host that keeps none. */
    private UserTools userToolsUi;
    private UserToolUiService userToolUiService;
    /** Null leaves the "Memory" tab out. */
    private UserMemoryUiService memoryUi;
    /** Whose zone is what — the users' own, else the installation's ({@code mindconnect.time-zone}). */
    private UserTimeZone userTimeZone;
    private Clock clock = Clock.systemUTC();

    public ProfileUiController(ApiTokenService tokens, UserService userService, NamespaceService namespaceService,
                               NamespaceMembers members, ScopeSupplier scope, HostNamespaces hosts,
                               @org.springframework.beans.factory.annotation.Value("${mindconnect.auth.enabled:false}")
                               boolean authEnabled) {
        this.tokens = tokens;
        this.userService = userService;
        this.namespaceService = namespaceService;
        this.members = members;
        this.scope = scope;
        this.offer = new MembershipAnswers.NamespaceOffer(namespaceService, hosts);
        this.authEnabled = authEnabled;
        // The JVM's until the host's zones are set, as every server's are (see optionalParts).
        this.userTimeZone = UserTimeZone.system();
    }

    /**
     * What a host may or may not have; kept out of the constructor because none of it is
     * needed for a profile — each tab says so, or is left out, where its part is missing.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void optionalParts(org.springframework.beans.factory.ObjectProvider<ToolConnections> toolConnections,
                       org.springframework.beans.factory.ObjectProvider<UserTools> userTools,
                       org.springframework.beans.factory.ObjectProvider<UserToolUiService> userToolRows,
                       org.springframework.beans.factory.ObjectProvider<UserTimeZone> userTimeZone,
                       org.springframework.beans.factory.ObjectProvider<UserMemoryUiService> memoryUi) {
        this.toolConnections = toolConnections.getIfAvailable();
        this.userToolsUi = userTools.getIfAvailable();
        this.userToolUiService = userToolRows.getIfAvailable();
        this.memoryUi = memoryUi.getIfAvailable();
        timeZones(userTimeZone.getIfAvailable());
    }

    /** The clock a token's lifetime is counted from — for tests. */
    @TestOnly
    ProfileUiController clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    /** Where the installation's zone comes from — for a host that resolves zones its own way, and for tests. */
    ProfileUiController timeZones(UserTimeZone userTimeZone) {
        if (userTimeZone != null) this.userTimeZone = userTimeZone;
        return this;
    }

    /**
     * @param section   the tab to open, {@code connections} for one; null for the first
     * @param connected what a sign-in at a provider came back with, shown as a toast; null for none
     */
    @GetMapping
    public UiPage profile(@CurrentUser UserId id, @AuthenticationPrincipal OidcUser principal,
                          @org.springframework.web.bind.annotation.RequestParam(required = false) String section,
                          @org.springframework.web.bind.annotation.RequestParam(required = false) String connected) {
        UiPage page = new ProfilePage(
                new ProfilePage.Account(id, namespaceService.actor(id), userService.findUser(id).orElse(null),
                        principal == null ? null : principal.getFullName(), principal == null ? null : principal.getEmail(),
                        tokens.list(id), authEnabled),
                new ProfilePage.NamespaceChoice(offer.servedFor(id), namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen(), scope.namespace()),
                new ProfilePage.ToolSetup(connectionCards(id),
                        toolConnections != null && toolConnections.available(),
                        userToolUiService == null ? List.of() : userToolUiService.rows(id),
                        userToolsUi == null ? java.util.Map.of() : userToolsUi.catalogue(),
                        userToolsUi != null && userToolsUi.available()))
                .timeZone(userTimeZone.zoneOf(id))
                .memoryTab(memoryUi == null ? null : memoryUi.tab(id).orElse(null))
                .section(section)
                .render();
        return connected == null || connected.isBlank() ? page : page.toast(UiToast.info(connected).title("Connections"));
    }

    /** Takes effect on the agents' next tool call and prompt. */
    @PostMapping("/time-zone")
    public UiPatch saveTimeZone(@CurrentUser UserId id, @RequestBody Map<String, Object> raw) {
        String wanted = new FormBody(raw).str("timeZone");
        User updated;
        try {
            if (wanted == null || wanted.isBlank()) {
                throw new IllegalArgumentException("Choose a time zone, such as Europe/Zurich.");
            }
            updated = userService.setTimeZone(id, wanted);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().patch(UiPatch.Operation.replace(ProfilePage.TIME_ZONE_FORM_ID,
                    ProfilePage.timeZoneForm(userService.timeZone(id).orElse(null), userTimeZone.zoneOf(id), e.getMessage())));
        }
        java.time.ZoneId zone = userTimeZone.zoneOf(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.TIME_ZONE_FORM_ID,
                        ProfilePage.timeZoneForm(updated.timeZone(), zone, null)))
                .toast(UiToast.success("Your agents now read and show times in " + zone.getId() + ".")
                        .title("Time zone saved"));
    }

    /**
     * The action sits on every row, so a namespace the caller did not create — or the
     * open default one — is answered with the reason instead of a dialog.
     */
    @GetMapping("/namespaces/{id}/invite")
    public UiPatch inviteDialog(@CurrentUser UserId me, @PathVariable("id") String id) {
        Namespace namespace = new Namespace(id);
        if (namespace.equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen()) {
            return UiPatch.of().toast(UiToast.info("The default namespace is open to every signed-in user.")
                    .title("Nobody to invite"));
        }
        return namespaceService.findNamespace(namespace)
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> dialog(INVITE_DIALOG_ID, "Invite into " + ns.label(), ProfilePage.inviteForm(ns, null)))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' invites.")
                        .title("Not yours to invite into")));
    }

    /** A malformed address, or one already listed, keeps the dialog open and says why. */
    @PostMapping("/namespaces/{id}/members")
    public UiPatch invite(@CurrentUser UserId me, @PathVariable("id") String id,
                          @RequestBody Map<String, Object> raw) {
        Namespace namespace = new Namespace(id);
        FormBody body = new FormBody(raw);
        ai.mindconnect.namespace.domain.Email invitee;
        NamespaceRole role;
        try {
            role = NamespaceRole.of(body.str("role"));
            invitee = members.invite(namespace, me, body.str("email"), role);
        } catch (IllegalArgumentException e) {
            return namespaceService.findNamespace(namespace)
                    .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                    .map(ns -> dialog(INVITE_DIALOG_ID, "Invite into " + ns.label(), ProfilePage.inviteForm(ns, e.getMessage())))
                    .orElseGet(() -> UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                            .toast(MembershipAnswers.refused(e.getMessage(), "Not invited")));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(namespaceService.actor(me),
                        offer.servedFor(me), namespaceService.defaultNamespace(), namespaceService.defaultIsOpen(),
                        scope.namespace())))
                .toast(MembershipAnswers.invited(invitee, role, id));
    }

    /** Leaving the current namespace lands the caller in the one the address serves, so the whole shell is rendered again. */
    @PostMapping("/namespaces/{id}/leave")
    public ResponseEntity<Object> leave(@CurrentUser UserId me, @PathVariable("id") String id,
                                        HttpServletRequest request) {
        Namespace namespace = new Namespace(id);
        try {
            members.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(UiPatch.of().toast(MembershipAnswers.refused(e.getMessage(), "Not left")));
        }
        return afterLeaving(request, me, namespace, MembershipAnswers.left(id));
    }

    /** Only its creator may delete a namespace. */
    @DeleteMapping("/namespaces/{id}")
    public ResponseEntity<Object> delete(@CurrentUser UserId me, @PathVariable("id") String id,
                                         HttpServletRequest request) {
        Namespace namespace = new Namespace(id);
        try {
            members.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.ok(UiPatch.of().toast(MembershipAnswers.refused(e.getMessage(), "Not deleted")));
        }
        return afterLeaving(request, me, namespace, MembershipAnswers.deleted(id));
    }

    /** Out of the current namespace the address's one is entered, as on the namespaces screen; out of another the table is refreshed. */
    private ResponseEntity<Object> afterLeaving(HttpServletRequest request, UserId me, Namespace left, UiToast toast) {
        return MembershipAnswers.afterLeaving(request, me, left, scope.namespace(), offer, userService)
                .orElseGet(() -> refreshedNamespaces(me, toast));
    }

    private ResponseEntity<Object> refreshedNamespaces(UserId me, UiToast toast) {
        List<NamespaceDefinition> remaining = offer.servedFor(me);
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(namespaceService.actor(me),
                        remaining, namespaceService.defaultNamespace(), namespaceService.defaultIsOpen(), scope.namespace())))
                // A deleted namespace takes its variables with it — the tab must not keep showing them.
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACE_ENVIRONMENT_ID,
                        ProfilePage.namespaceVariables(namespaceService.actor(me), remaining, namespaceService.defaultNamespace(),
                                namespaceService.defaultIsOpen())))
                .toast(toast));
    }

    @PostMapping("/namespaces/dialog/close")
    public UiPatch closeInviteDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID));
    }

    @GetMapping("/environment/new")
    public UiPatch newVariable() {
        return dialog(ENVIRONMENT_DIALOG_ID, "Add variable", ProfilePage.environmentForm(null));
    }

    /** Replaces the value of a variable with that name; a refused name keeps the dialog open with the reason. */
    @PostMapping("/environment")
    public UiPatch addVariable(@CurrentUser UserId id, @RequestBody Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").strip();
        User updated;
        try {
            updated = userService.putVariable(id, name, body.str("value"));
        } catch (IllegalArgumentException e) {
            return dialog(ENVIRONMENT_DIALOG_ID, "Add variable", ProfilePage.environmentForm(e.getMessage()));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.ENVIRONMENT_ID, ProfilePage.environment(updated.environment())))
                .toast(UiToast.success("Configs referring to ${" + name + "} now use your value.").title("Variable saved"));
    }

    @DeleteMapping("/environment/{name}")
    public UiPatch removeVariable(@CurrentUser UserId id, @PathVariable("name") String name) {
        boolean removed = userService.removeVariable(id, name);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.ENVIRONMENT_ID, ProfilePage.environment(userService.environment(id))))
                .toast(removed
                        ? UiToast.success("Configs referring to ${" + name + "} fall back to the namespace's or the server's value.").title("Variable removed")
                        : UiToast.error("You have no variable called " + name + ".").title("Nothing removed"));
    }

    @PostMapping("/environment/dialog/close")
    public UiPatch closeVariableDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID));
    }

    @GetMapping("/tokens/new")
    public UiPatch newToken() {
        return dialog(CREATE_DIALOG_ID, "New API token", ProfilePage.newTokenForm(null));
    }

    /** Swaps the form dialog for the one that shows the secret; a refused name or expiry keeps the form open. */
    @PostMapping("/tokens")
    public UiPatch create(@CurrentUser UserId id, @RequestBody Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        ApiTokenService.Issued issued;
        try {
            issued = tokens.issue(id, body.str("name"), expiry(body.str("expiresIn")));
        } catch (IllegalArgumentException e) {
            return dialog(CREATE_DIALOG_ID, "New API token", ProfilePage.newTokenForm(e.getMessage()));
        }
        return dialog(SECRET_DIALOG_ID, "API token \"" + issued.token().name() + "\" created",
                        ProfilePage.secretView(issued.secret(), baseUrl(), authEnabled))
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.TOKENS_ID, ProfilePage.tokenTable(tokens.list(id))));
    }

    @PostMapping("/tokens/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.remove(SECRET_DIALOG_ID));
    }

    @DeleteMapping("/tokens/{id}")
    public UiPatch revoke(@CurrentUser UserId id, @PathVariable("id") String tokenId) {
        boolean revoked;
        try {
            revoked = tokens.revoke(id, ApiTokenId.of(tokenId));
        } catch (IllegalArgumentException e) {
            revoked = false;
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.TOKENS_ID, ProfilePage.tokenTable(tokens.list(id))))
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


    /** Where the example request in the secret dialog points: this installation, as the browser reached it. */
    private static String baseUrl() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException outsideARequest) {
            return "https://<host>";
        }
    }

    private List<ConnectionsComponent.Card> connectionCards(UserId id) {
        if (toolConnections == null) return List.of();
        return toolConnections.specs().stream()
                .map(spec -> new ConnectionsComponent.Card(spec, toolConnections.of(id, spec.provider()),
                        toolConnections.tester(spec.provider()).isPresent()))
                .toList();
    }

    private static UiPatch dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(id))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
