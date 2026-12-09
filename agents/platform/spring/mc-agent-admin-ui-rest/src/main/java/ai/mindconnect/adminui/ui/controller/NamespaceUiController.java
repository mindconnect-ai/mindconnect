package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.adminui.namespaces.PersonalNamespace;
import ai.mindconnect.adminui.service.NamespaceMembers;
import ai.mindconnect.adminui.ui.component.EnvironmentVariables;
import ai.mindconnect.adminui.ui.page.NamespacesPage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

/**
 * The namespaces screen and the header switcher's endpoints. What the signed-in
 * user may switch to, invite into or change is the {@link NamespaceService}'s
 * answer, not a permission of the screen.
 *
 * <p>Switching and creating end in a redirect to the agents list rather than
 * a patch: the whole shell has to be rendered again in the new namespace,
 * and the SPA follows the redirect to a fresh page.
 */
@RestController
@RequestMapping(NamespacesPage.API)
public class NamespaceUiController {

    static final String CREATE_DIALOG_ID = "namespace-create-dialog";
    static final String ENVIRONMENT_DIALOG_ID = "namespace-environment-dialog";
    static final String ENVIRONMENT_FORM_ID = "namespace-environment-form";
    static final String NOT_A_CREATOR = "Creating namespaces is not open to you here: whoever runs this installation"
            + " decides who may.";
    /** Where a switch lands: the agents of the namespace just entered. */
    static final URI AFTER_SWITCH = URI.create("/admin/api/agents");

    private final NamespaceService namespaceService;
    private final UserRepository userRepository;
    private final UserService userService;
    private final NamespaceMembers members;
    private final ScopeSupplier scope;
    private final HostNamespaces hosts;
    private final MembershipAnswers.NamespaceOffer offer;
    private final PersonalNamespace personal;

    public NamespaceUiController(NamespaceService namespaceService, UserRepository userRepository, UserService userService,
                                 NamespaceMembers members, ScopeSupplier scope, HostNamespaces hosts,
                                 PersonalNamespace personal) {
        this.namespaceService = namespaceService;
        this.userRepository = userRepository;
        this.userService = userService;
        this.members = members;
        this.scope = scope;
        this.hosts = hosts;
        this.offer = new MembershipAnswers.NamespaceOffer(namespaceService, hosts);
        this.personal = personal;
    }

    @GetMapping
    public UiPage page(@CurrentUser UserId me) {
        return pageFor(me);
    }

    /**
     * Enters {@code id} for the rest of the browser session — a POST: it changes what the user works in.
     * A namespace this address does not serve is refused: entered, the next request would drop it
     * and work in the address's own namespace without a word. A refusal is a toast, since the client
     * applies a patch only from a 2xx answer.
     */
    @PostMapping("/switch/{id}")
    public ResponseEntity<Object> switchTo(@CurrentUser UserId me, @PathVariable("id") String id,
                                           HttpServletRequest request) {
        Namespace target;
        try {
            target = new Namespace(id);
        } catch (IllegalArgumentException e) {
            target = null;
        }
        // One answer for an unknown id and a namespace of others: nobody learns which namespaces exist.
        if (target == null || !namespaceService.canAccess(me, target)) {
            return notSwitched("'" + id + "' is not one of your namespaces.");
        }
        if (!hosts.serves(request.getServerName(), target, namespaceService)) {
            return notSwitched("This address does not serve '" + id + "'. Open it under the address it belongs to.");
        }
        enter(request, me, target);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(AFTER_SWITCH).build();
    }

    private static ResponseEntity<Object> notSwitched(String reason) {
        return ResponseEntity.ok(UiPatch.of().toast(MembershipAnswers.refused(reason, "Not switched")));
    }

    @GetMapping("/new")
    public UiPatch newNamespace(@CurrentUser UserId me) {
        if (!namespaceService.mayCreate(me)) {
            return UiPatch.of().toast(MembershipAnswers.refused(NOT_A_CREATOR, "Not created"));
        }
        return dialog(CREATE_DIALOG_ID, "New namespace", NamespacesPage.createForm(null));
    }

    /**
     * Creates the namespace as one of this address's brand, makes it the session's, and lands on its
     * (empty) agents list.
     */
    @PostMapping
    public ResponseEntity<Object> create(@CurrentUser UserId user, @RequestBody Map<String, Object> raw,
                                         HttpServletRequest request) {
        if (!namespaceService.mayCreate(user)) {
            return ResponseEntity.ok(dialog(CREATE_DIALOG_ID, "New namespace", NamespacesPage.createForm(NOT_A_CREATOR)));
        }
        FormBody body = new FormBody(raw);
        NamespaceDefinition created;
        try {
            created = namespaceService.create(body.str("id"), body.str("displayName"), user,
                    hosts.namespaceOf(request.getServerName()).orElse(null));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(dialog(CREATE_DIALOG_ID, "New namespace", NamespacesPage.createForm(e.getMessage())));
        }
        enter(request, user, created.id());
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(AFTER_SWITCH).build();
    }

    /**
     * Creates the namespace of their own the page offers, as one of this address's brand, and enters it
     * like a created one. Without an offer (any more) — the name is taken, or it exists already — the
     * page is shown again with the reason.
     */
    @PostMapping("/personal")
    public ResponseEntity<Object> createPersonal(@CurrentUser UserId me, HttpServletRequest request) {
        Namespace brand = hosts.namespaceOf(request.getServerName()).orElse(null);
        NamespaceDefinition created = personal.create(me, brand).orElse(null);
        if (created == null) {
            return ResponseEntity.ok(pageFor(me).toast(MembershipAnswers.refused(
                    "There is no namespace of your own to create here: you have one, or its name is taken.",
                    "Not created")));
        }
        enter(request, me, created.id());
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(AFTER_SWITCH).build();
    }

    @PostMapping("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID));
    }

    /** Opens the "Add variable" dialog for {@code id}; its admins set variables, anyone else is told so. */
    @GetMapping("/{id}/environment/new")
    public UiPatch newVariable(@CurrentUser UserId me, @PathVariable("id") String id) {
        Namespace namespace = new Namespace(id);
        return namespaceService.findNamespace(namespace)
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> dialog(ENVIRONMENT_DIALOG_ID, "Add variable to " + ns.label(), environmentForm(id, null)))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' sets its variables.")
                        .title("Not yours to configure")));
    }

    /** Replaces the value of a variable with that name; a refused name keeps the dialog open with the reason. */
    @PostMapping("/{id}/environment")
    public UiPatch addVariable(@CurrentUser UserId me, @PathVariable("id") String id,
                               @RequestBody Map<String, Object> raw) {
        Namespace namespace = new Namespace(id);
        FormBody body = new FormBody(raw);
        String name = body.str("name") == null ? null : body.str("name").strip();
        NamespaceDefinition updated;
        try {
            updated = namespaceService.putVariable(namespace, me, name, body.str("value"));
        } catch (IllegalArgumentException e) {
            return dialog(ENVIRONMENT_DIALOG_ID, "Add variable to " + id, environmentForm(id, e.getMessage()));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID))
                .patch(UiPatch.Operation.replace(EnvironmentVariables.namespaceTableId(namespace),
                        EnvironmentVariables.namespaceTable(updated, NamespacesPage.API)))
                .toast(UiToast.success("Configs in '" + id + "' referring to ${" + name + "} now use this value.").title("Variable saved"));
    }

    @DeleteMapping("/{id}/environment/{name}")
    public UiPatch removeVariable(@CurrentUser UserId me, @PathVariable("id") String id,
                                  @PathVariable("name") String name) {
        Namespace namespace = new Namespace(id);
        NamespaceDefinition updated;
        try {
            updated = namespaceService.removeVariable(namespace, me, name).orElse(null);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not removed"));
        }
        if (updated == null) {
            return UiPatch.of().toast(UiToast.error("'" + id + "' has no variable called " + name + ".").title("Nothing removed"));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(EnvironmentVariables.namespaceTableId(namespace),
                        EnvironmentVariables.namespaceTable(updated, NamespacesPage.API)))
                .toast(UiToast.success("Configs in '" + id + "' referring to ${" + name + "} fall back to the server's value.").title("Variable removed"));
    }

    private static UiForm environmentForm(String id, String error) {
        return EnvironmentVariables.form(ENVIRONMENT_FORM_ID, error,
                NamespacesPage.API + "/" + id + "/environment", NamespacesPage.API + "/dialog/close");
    }

    @PostMapping("/{id}/members")
    public UiPage invite(@CurrentUser UserId me, @PathVariable("id") String id,
                         @RequestBody Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        ai.mindconnect.namespace.domain.Email invitee;
        NamespaceRole role;
        try {
            role = NamespaceRole.of(body.str("role"));
            invitee = members.invite(new Namespace(id), me, body.str("email"), role);
        } catch (IllegalArgumentException e) {
            return pageFor(me).toast(MembershipAnswers.refused(e.getMessage(), "Not invited"));
        }
        return pageFor(me).toast(MembershipAnswers.invited(invitee, role, id));
    }

    @DeleteMapping("/{id}/members/{member}")
    public UiPage remove(@CurrentUser UserId me, @PathVariable("id") String id,
                         @PathVariable("member") String member) {
        try {
            members.remove(new Namespace(id), me, member);
        } catch (IllegalArgumentException e) {
            return pageFor(me).toast(UiToast.error(e.getMessage()).title("Not removed"));
        }
        return pageFor(me).toast(UiToast.success(member + " is no longer in '" + id + "'.").title("Removed"));
    }

    /** Makes {@code member} an admin of {@code id} — they shape it from now on, except deleting it. */
    @PostMapping("/{id}/members/{member}/promote")
    public UiPage promote(@CurrentUser UserId me, @PathVariable("id") String id,
                          @PathVariable("member") String member) {
        try {
            members.promote(new Namespace(id), me, member);
        } catch (IllegalArgumentException e) {
            return pageFor(me).toast(UiToast.error(e.getMessage()).title("Not promoted"));
        }
        return pageFor(me).toast(UiToast.success(member + " shapes '" + id + "' now.").title("Admin"));
    }

    /** Makes {@code member} a user of {@code id} again; the creator stays an admin. */
    @PostMapping("/{id}/members/{member}/demote")
    public UiPage demote(@CurrentUser UserId me, @PathVariable("id") String id,
                         @PathVariable("member") String member) {
        try {
            members.demote(new Namespace(id), me, member);
        } catch (IllegalArgumentException e) {
            return pageFor(me).toast(UiToast.error(e.getMessage()).title("Not demoted"));
        }
        return pageFor(me).toast(UiToast.success(member + " uses '" + id + "' now — chat and running workflows.")
                .title("User"));
    }

    /** The caller leaves {@code id}; leaving the current namespace lands in the one the address serves. */
    @PostMapping("/{id}/leave")
    public ResponseEntity<Object> leave(@CurrentUser UserId me, @PathVariable("id") String id,
                                        HttpServletRequest request) {
        Namespace namespace = new Namespace(id);
        try {
            members.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(pageFor(me).toast(MembershipAnswers.refused(e.getMessage(), "Not left")));
        }
        return afterLeaving(request, me, namespace, MembershipAnswers.left(id));
    }

    /** Only its creator may delete a namespace. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Object> delete(@CurrentUser UserId me, @PathVariable("id") String id,
                                         HttpServletRequest request) {
        Namespace namespace = new Namespace(id);
        try {
            members.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.ok(pageFor(me).toast(MembershipAnswers.refused(e.getMessage(), "Not deleted")));
        }
        return afterLeaving(request, me, namespace, MembershipAnswers.deleted(id));
    }

    private ResponseEntity<Object> afterLeaving(HttpServletRequest request, UserId me, Namespace left, UiToast toast) {
        return MembershipAnswers.afterLeaving(request, me, left, scope.namespace(), offer, userService)
                .orElseGet(() -> ResponseEntity.ok(pageFor(me).toast(toast)));
    }

    private void enter(HttpServletRequest request, UserId me, Namespace namespace) {
        MembershipAnswers.enter(request, me, namespace, userService);
    }

    private UiPage pageFor(UserId me) {
        Namespace brand = offer.brand().orElse(null);
        return new NamespacesPage(namespaceService.actor(me), scope.namespace(), namespaceService.defaultNamespace(),
                namespaceService.defaultIsOpen(), offer.servedFor(me), userRepository.findAll(),
                personal.offer(me, brand).orElse(null)).mayCreate(namespaceService.mayCreate(me)).render();
    }

    private static UiPatch dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(id))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
