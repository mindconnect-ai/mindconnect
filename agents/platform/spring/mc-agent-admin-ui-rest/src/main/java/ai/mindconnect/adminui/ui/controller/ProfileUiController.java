package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.service.NamespaceMembers;
import ai.mindconnect.adminui.setup.ToolConnections;
import ai.mindconnect.adminui.setup.ToolVariables;
import ai.mindconnect.adminui.setup.UserTools;
import ai.mindconnect.adminui.ui.component.ConnectionsComponent;
import ai.mindconnect.adminui.ui.component.UserToolsComponent;
import ai.mindconnect.adminui.ui.page.ProfilePage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.tool.domain.ToolVariable;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.ApiTokenId;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;
import org.springframework.http.HttpStatus;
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
import java.util.Optional;

/**
 * The profile page behind the header avatar, the dialogs that issue and
 * revoke the signed-in user's API tokens, and the members into the
 * namespaces they created. Everything here acts on the caller's
 * own tokens only — the token id in a revoke is checked against the owner, and
 * a foreign id is answered like a missing one.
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
    private final boolean authEnabled;
    /** What the installed tools declare they need from a user; null on a host without tools. */
    private ToolVariables toolVariables;
    /** What they ask to be connected, and what this user attached; null likewise. */
    private ToolConnections toolConnections;
    /** What this user keeps in their own tool account; null on a host that keeps none. */
    private UserTools userToolsUi;
    /** Builds the rows of the "My tools" tab — the same ones its own controller renders after a change. */
    private UserToolUiController userToolUiController;
    /** The "Memory" tab — what agents remember about the user; null leaves the tab out. */
    private UserMemoryUiController memoryUi;
    /** Whose zone is what — the users' own, else the installation's ({@code mindconnect.time-zone}). */
    private UserTimeZone userTimeZone;
    private Clock clock = Clock.systemUTC();

    public ProfileUiController(ApiTokenService tokens, UserService userService, NamespaceService namespaceService,
                               NamespaceMembers members, ScopeSupplier scope,
                               @org.springframework.beans.factory.annotation.Value("${mindconnect.auth.enabled:false}")
                               boolean authEnabled) {
        this.tokens = tokens;
        this.userService = userService;
        this.namespaceService = namespaceService;
        this.members = members;
        this.scope = scope;
        this.authEnabled = authEnabled;
        // The JVM's until the host's zones are set, as every server's are (see optionalParts).
        this.userTimeZone = UserTimeZone.system();
    }

    /**
     * What a host may or may not have: the tool modules' tabs, the memory tab, its own way of
     * resolving zones. Kept out of the constructor because none of it is needed for a profile —
     * each tab says so, or is left out, where its part is missing.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void optionalParts(org.springframework.beans.factory.ObjectProvider<ToolVariables> toolVariables,
                       org.springframework.beans.factory.ObjectProvider<ToolConnections> toolConnections,
                       org.springframework.beans.factory.ObjectProvider<UserTools> userTools,
                       org.springframework.beans.factory.ObjectProvider<UserToolUiController> userToolRows,
                       org.springframework.beans.factory.ObjectProvider<UserTimeZone> userTimeZone,
                       org.springframework.beans.factory.ObjectProvider<UserMemoryUiController> memoryUi) {
        this.toolVariables = toolVariables.getIfAvailable();
        this.toolConnections = toolConnections.getIfAvailable();
        this.userToolsUi = userTools.getIfAvailable();
        this.userToolUiController = userToolRows.getIfAvailable();
        this.memoryUi = memoryUi.getIfAvailable();
        timeZones(userTimeZone.getIfAvailable());
    }

    /** The clock a token's lifetime is counted from — for tests. */
    ProfileUiController clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    /** Where the installation's zone comes from — for a host that resolves zones its own way, and for tests. */
    ProfileUiController timeZones(UserTimeZone userTimeZone) {
        if (userTimeZone != null) this.userTimeZone = userTimeZone;
        return this;
    }

    @GetMapping
    public UiPage profile(@AuthenticationPrincipal OidcUser user) {
        UserId id = userId(user);
        return new ProfilePage(
                new ProfilePage.Account(id, namespaceService.actor(id), userService.find(id).orElse(null),
                        user == null ? null : user.getFullName(), user == null ? null : user.getEmail(),
                        tokens.list(id), authEnabled),
                new ProfilePage.NamespaceChoice(namespaceService.forUser(id), namespaceService.defaultNamespace(),
                        namespaceService.defaultIsOpen(), scope.namespace()),
                new ProfilePage.ToolSetup(toolVariableRows(id), connectionCards(id),
                        toolConnections != null && toolConnections.available(),
                        userToolUiController == null ? List.of() : userToolUiController.rows(id),
                        userToolsUi == null ? java.util.Map.of() : userToolsUi.catalogue(),
                        userToolsUi != null && userToolsUi.available()))
                .timeZone(userTimeZone.zoneOf(id))
                .memoryTab(memoryUi == null ? null : memoryUi.tab(id).orElse(null))
                .render();
    }

    /**
     * Saves the zone the user lives in, as {@link UserService#setTimeZone}
     * checks it, and shows the form again — with the reason when the value is
     * no zone. Takes effect on the agents' next tool call and prompt.
     */
    @PostMapping("/time-zone")
    public UiPatch saveTimeZone(@AuthenticationPrincipal OidcUser user, @RequestBody Map<String, Object> raw) {
        UserId id = userId(user);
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
     * Opens the invite dialog for one of the caller's namespaces. The action sits on every
     * row, so a namespace the caller did not create — or the open default one — is
     * answered with the reason instead of a dialog.
     */
    @GetMapping("/namespaces/{id}/invite")
    public UiPatch inviteDialog(@AuthenticationPrincipal OidcUser user, @PathVariable("id") String id) {
        UserId me = userId(user);
        Namespace namespace = new Namespace(id);
        if (namespace.equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen()) {
            return UiPatch.of().toast(UiToast.info("The default namespace is open to every signed-in user.")
                    .title("Nobody to invite"));
        }
        return namespaceService.find(namespace)
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> dialog(INVITE_DIALOG_ID, "Invite into " + ns.label(), ProfilePage.inviteForm(ns, null)))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' invites.")
                        .title("Not yours to invite into")));
    }

    /**
     * Invites the address named in the dialog in the role it asked for, closes it and
     * re-renders the namespaces table. A malformed address, or one already listed,
     * keeps the dialog open and says why.
     */
    @PostMapping("/namespaces/{id}/members")
    public UiPatch invite(@AuthenticationPrincipal OidcUser user, @PathVariable("id") String id,
                          @RequestBody Map<String, Object> raw) {
        UserId me = userId(user);
        Namespace namespace = new Namespace(id);
        FormBody body = new FormBody(raw);
        ai.mindconnect.namespace.domain.Email invitee;
        NamespaceRole role;
        try {
            role = NamespaceRole.of(body.str("role"));
            invitee = members.invite(namespace, me, body.str("email"), role);
        } catch (IllegalArgumentException e) {
            return namespaceService.find(namespace)
                    .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                    .map(ns -> dialog(INVITE_DIALOG_ID, "Invite into " + ns.label(), ProfilePage.inviteForm(ns, e.getMessage())))
                    .orElseGet(() -> UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                            .toast(UiToast.error(e.getMessage()).title("Not invited")));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(INVITE_DIALOG_ID))
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(namespaceService.actor(me),
                        namespaceService.forUser(me), namespaceService.defaultNamespace(), namespaceService.defaultIsOpen(),
                        scope.namespace())))
                .toast(UiToast.success(invitee + (role == NamespaceRole.ADMIN ? " may now shape '" : " may now work in '")
                        + id + "'.").title("Invited"));
    }

    /**
     * The caller leaves one of their namespaces. Leaving the one they are in lands them
     * in the default namespace, through the switch — the whole shell has to be rendered
     * again there.
     */
    @PostMapping("/namespaces/{id}/leave")
    public ResponseEntity<Object> leave(@AuthenticationPrincipal OidcUser user, @PathVariable("id") String id) {
        UserId me = userId(user);
        Namespace namespace = new Namespace(id);
        try {
            members.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not left")));
        }
        return afterLeaving(me, namespace, "You are no longer a member of '" + id + "'.", "Left");
    }

    /** Deletes one of the caller's namespaces with everything in it; only its creator may. */
    @DeleteMapping("/namespaces/{id}")
    public ResponseEntity<Object> delete(@AuthenticationPrincipal OidcUser user, @PathVariable("id") String id) {
        UserId me = userId(user);
        Namespace namespace = new Namespace(id);
        try {
            members.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.ok(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not deleted")));
        }
        return afterLeaving(me, namespace, "Namespace '" + id + "' and everything in it are gone.", "Deleted");
    }

    /**
     * Out of the current namespace: the default one becomes the remembered choice and the
     * shell is rendered again there (the binding filter drops a session choice the user
     * may no longer use and falls back to the remembered one); out of another: refresh
     * the table.
     */
    private ResponseEntity<Object> afterLeaving(UserId me, Namespace left, String message, String title) {
        if (left.equals(scope.namespace())) {
            userService.selectNamespace(me, namespaceService.defaultNamespace());
            return ResponseEntity.status(HttpStatus.SEE_OTHER).location(NamespaceUiController.AFTER_SWITCH).build();
        }
        List<NamespaceDefinition> remaining = namespaceService.forUser(me);
        return ResponseEntity.ok(UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACES_ID, ProfilePage.namespaces(namespaceService.actor(me),
                        remaining, namespaceService.defaultNamespace(), namespaceService.defaultIsOpen(), scope.namespace())))
                // A deleted namespace takes its variables with it — the tab must not keep showing them.
                .patch(UiPatch.Operation.replace(ProfilePage.NAMESPACE_ENVIRONMENT_ID,
                        ProfilePage.namespaceVariables(namespaceService.actor(me), remaining, namespaceService.defaultNamespace())))
                .toast(UiToast.success(message).title(title)));
    }

    @PostMapping("/namespaces/dialog/close")
    public UiPatch closeInviteDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(INVITE_DIALOG_ID));
    }

    /** Opens the "Add variable" dialog. */
    @GetMapping("/environment/new")
    public UiPatch newVariable() {
        return dialog(ENVIRONMENT_DIALOG_ID, "Add variable", ProfilePage.environmentForm(null));
    }

    /**
     * The same dialog for a variable the tools declared, with the name already
     * in it. A name no tool declares is not refused — it is simply the plain
     * form again, which is what somebody typing a URL by hand deserves.
     */
    @GetMapping("/environment/new/{name}")
    public UiPatch newDeclaredVariable(@PathVariable("name") String name) {
        return declared(name)
                .map(variable -> dialog(ENVIRONMENT_DIALOG_ID, "Set " + variable.title(),
                        ProfilePage.environmentForm(variable, null)))
                .orElseGet(() -> dialog(ENVIRONMENT_DIALOG_ID, "Add variable", ProfilePage.environmentForm(null)));
    }

    /**
     * Adds the variable — or replaces the value of one with that name — closes the
     * dialog and re-renders the table. A refused name keeps the dialog open with the reason.
     */
    @PostMapping("/environment")
    public UiPatch addVariable(@AuthenticationPrincipal OidcUser user, @RequestBody Map<String, Object> raw) {
        UserId id = userId(user);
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
                .patch(UiPatch.Operation.replace(ProfilePage.TOOL_VARIABLES_ID,
                        ProfilePage.toolVariables(toolVariableRows(id))))
                .toast(UiToast.success("Configs referring to ${" + name + "} now use your value.").title("Variable saved"));
    }

    @DeleteMapping("/environment/{name}")
    public UiPatch removeVariable(@AuthenticationPrincipal OidcUser user, @PathVariable("name") String name) {
        UserId id = userId(user);
        boolean removed = userService.removeVariable(id, name);
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(ProfilePage.ENVIRONMENT_ID, ProfilePage.environment(userService.environment(id))))
                .patch(UiPatch.Operation.replace(ProfilePage.TOOL_VARIABLES_ID,
                        ProfilePage.toolVariables(toolVariableRows(id))))
                .toast(removed
                        ? UiToast.success("Configs referring to ${" + name + "} fall back to the namespace's or the server's value.").title("Variable removed")
                        : UiToast.error("You have no variable called " + name + ".").title("Nothing removed"));
    }

    @PostMapping("/environment/dialog/close")
    public UiPatch closeVariableDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID));
    }

    /** Opens the "New token" dialog. */
    @GetMapping("/tokens/new")
    public UiPatch newToken() {
        return dialog(CREATE_DIALOG_ID, "New API token", ProfilePage.newTokenForm(null));
    }

    /**
     * Issues the token, refreshes the list, and swaps the form dialog for the
     * one that shows the secret. A refused name or expiry keeps the form open
     * with the reason.
     */
    @PostMapping("/tokens")
    public UiPatch create(@AuthenticationPrincipal OidcUser user, @RequestBody Map<String, Object> raw) {
        UserId id = userId(user);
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

    /** Closes whichever token dialog is open; the page behind stays as it is. */
    @PostMapping("/tokens/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.remove(SECRET_DIALOG_ID));
    }

    @DeleteMapping("/tokens/{id}")
    public UiPatch revoke(@AuthenticationPrincipal OidcUser user, @PathVariable("id") String tokenId) {
        UserId id = userId(user);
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
            // an unknown choice gets the default
        }
        return clock.instant().plus(lifetime);
    }

    private static UserId userId(OidcUser user) {
        return UserId.of(SessionOwnership.userIdOf(user));
    }

    /** Where the example request in the secret dialog points: this installation, as the browser reached it. */
    private static String baseUrl() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException outsideARequest) {
            return "https://<host>";
        }
    }

    /** What the tools declare, as this user stands to each — empty on a host that has no tools. */
    private List<ProfilePage.ToolVariableRow> toolVariableRows(UserId id) {
        if (toolVariables == null) return List.of();
        return toolVariables.declared().stream()
                .map(variable -> new ProfilePage.ToolVariableRow(variable,
                        toolVariables.isSetByUser(id, variable.name()),
                        toolVariables.resolvesElsewhere(variable.name())))
                .toList();
    }

    /** What the installed tools ask this user to connect, with what they attached. */
    private List<ConnectionsComponent.Card> connectionCards(UserId id) {
        if (toolConnections == null) return List.of();
        return toolConnections.specs().stream()
                .map(spec -> new ConnectionsComponent.Card(spec, toolConnections.of(id, spec.provider()),
                        toolConnections.tester(spec.provider()).isPresent()))
                .toList();
    }

    /** The declaration behind a name, if the installed tools have one. */
    private Optional<ToolVariable> declared(String name) {
        if (toolVariables == null || name == null) return Optional.empty();
        return toolVariables.declared().stream().filter(v -> v.name().equals(name)).findFirst();
    }

    /** A dialog as a remove+append patch on the body-level dialog host, so a re-render replaces it in place. */
    private static UiPatch dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(id))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
