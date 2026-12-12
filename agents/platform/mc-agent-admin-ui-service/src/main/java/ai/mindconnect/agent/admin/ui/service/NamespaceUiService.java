package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.service.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.component.EnvironmentVariableComponent;
import ai.mindconnect.agent.admin.ui.page.NamespaceListPage;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.UserRepository;

import java.util.Map;
import java.util.function.Supplier;

/**
 * The namespaces screen and the header switcher. What the signed-in user may switch to, invite into or change is
 * the {@link NamespaceService}'s answer, not a permission of the screen; the screen only chooses between a dialog
 * and the reason why not.
 *
 * <p>A switch, a namespace of one's own, and leaving or deleting the namespace one works in land in another
 * namespace ({@link NamespaceLanding}): the whole shell is rendered again there, which the web layer does.
 */
@UiEndpoint(name = "Namespace", value = NamespaceListPage.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class NamespaceUiService {

    public static final String CREATE_DIALOG_ID = "namespace-create-dialog";
    static final String ENVIRONMENT_DIALOG_ID = "namespace-environment-dialog";
    static final String ENVIRONMENT_FORM_ID = "namespace-environment-form";
    public static final String NOT_A_CREATOR = "Creating namespaces is not open to you here: whoever runs this"
            + " installation decides who may.";

    private final NamespaceService namespaceService;
    private final UserRepository userRepository;
    private final UserService userService;
    private final NamespaceMemberService namespaceMemberService;
    private final PersonalNamespace personal;
    private final NamespaceOffer offer;

    public NamespaceUiService(NamespaceService namespaceService, UserRepository userRepository,
                              UserService userService, NamespaceMemberService namespaceMemberService, PersonalNamespace personal,
                              NamespaceOffer offer) {
        this.namespaceService = namespaceService;
        this.userRepository = userRepository;
        this.userService = userService;
        this.namespaceMemberService = namespaceMemberService;
        this.personal = personal;
        this.offer = offer;
    }

    @UiGet
    public UiPage page(@UiValue UserId me) {
        Namespace brand = offer.brand().orElse(null);
        return new NamespaceListPage(namespaceService.actor(me), offer.current(), namespaceService.defaultNamespace(),
                namespaceService.defaultIsOpen(), offer.servedFor(me), userRepository.findAll(),
                personal.offer(me, brand).orElse(null)).mayCreate(personal.mayCreate(me)).render();
    }

    /**
     * Enters {@code id} for the rest of the browser session. A namespace this address does not serve is
     * refused: entered, the next request would drop it and work in the address's own namespace without a
     * word. A refusal is a toast, since the client applies a patch only from a 2xx answer.
     */
    public NamespaceLanding switchTo(UserId me, String id) {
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
        if (!offer.serves(target)) {
            return notSwitched("This address does not serve '" + id + "'. Open it under the address it belongs to.");
        }
        return enter(me, target);
    }

    private static NamespaceLanding notSwitched(String reason) {
        return NamespaceLanding.show(UiPatch.of().toast(UiToast.error(reason).title("Not switched")));
    }

    @UiGet("/new")
    public UiPatch newNamespace(@UiValue UserId me) {
        if (!personal.mayCreate(me)) {
            return UiPatch.of().toast(UiToast.error(NOT_A_CREATOR).title("Not created"));
        }
        return dialog(CREATE_DIALOG_ID, "New namespace", NamespaceListPage.createForm(null));
    }

    /**
     * Creates the namespace of their own the page offers, as one of this address's brand, and enters it like a
     * created one. Without an offer (any more) — the name is taken, or it exists already — the page is shown
     * again with the reason.
     */
    public NamespaceLanding createPersonal(UserId me) {
        return personal.create(me, offer.brand().orElse(null))
                .map(created -> enter(me, created.id()))
                .orElseGet(() -> NamespaceLanding.show(page(me).toast(UiToast.error(
                        "There is no namespace of your own to create here: you have one, or its name is taken.")
                        .title("Not created"))));
    }

    @UiPost("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(CREATE_DIALOG_ID))
                .patch(UiPatch.Operation.remove(ENVIRONMENT_DIALOG_ID));
    }

    /** Opens the "Add variable" dialog for {@code id}; its admins set variables, anyone else is told so. */
    @UiGet("/{id}/environment/new")
    public UiPatch newVariable(@UiValue UserId me, String id) {
        Namespace namespace = new Namespace(id);
        return namespaceService.findNamespace(namespace)
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> dialog(ENVIRONMENT_DIALOG_ID, "Add variable to " + ns.label(), environmentForm(id, null)))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' sets its variables.")
                        .title("Not yours to configure")));
    }

    /** Replaces the value of a variable with that name; a refused name keeps the dialog open with the reason. */
    @UiPost("/{id}/environment")
    public UiPatch addVariable(@UiValue UserId me, String id, Map<String, Object> raw) {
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
                .patch(UiPatch.Operation.replace(EnvironmentVariableComponent.namespaceTableId(namespace),
                        EnvironmentVariableComponent.namespaceTable(updated, NamespaceListPage.API)))
                .toast(UiToast.success("Configs in '" + id + "' referring to ${" + name + "} now use this value.")
                        .title("Variable saved"));
    }

    @UiDelete("/{id}/environment/{name}")
    public UiPatch removeVariable(@UiValue UserId me, String id, String name) {
        Namespace namespace = new Namespace(id);
        NamespaceDefinition updated;
        try {
            updated = namespaceService.removeVariable(namespace, me, name).orElse(null);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not removed"));
        }
        if (updated == null) {
            return UiPatch.of().toast(UiToast.error("'" + id + "' has no variable called " + name + ".")
                    .title("Nothing removed"));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(EnvironmentVariableComponent.namespaceTableId(namespace),
                        EnvironmentVariableComponent.namespaceTable(updated, NamespaceListPage.API)))
                .toast(UiToast.success("Configs in '" + id + "' referring to ${" + name
                        + "} fall back to the server's value.").title("Variable removed"));
    }

    private static UiForm environmentForm(String id, String error) {
        return EnvironmentVariableComponent.form(ENVIRONMENT_FORM_ID, error,
                NamespaceListPage.API + "/" + id + "/environment", NamespaceListPage.API + "/dialog/close");
    }

    @UiPost("/{id}/members")
    public UiPage invite(@UiValue UserId me, String id, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        Email invitee;
        NamespaceRole role;
        try {
            role = NamespaceRole.of(body.str("role"));
            invitee = namespaceMemberService.invite(new Namespace(id), me, body.str("email"), role);
        } catch (IllegalArgumentException e) {
            return page(me).toast(UiToast.error(e.getMessage()).title("Not invited"));
        }
        return page(me).toast(invited(invitee, role, id));
    }

    @UiDelete("/{id}/members/{member}")
    public UiPage remove(@UiValue UserId me, String id, String member) {
        return changed(me, () -> namespaceMemberService.remove(new Namespace(id), me, member), "Not removed",
                UiToast.success(member + " is no longer in '" + id + "'.").title("Removed"));
    }

    /** Makes {@code member} an admin of {@code id} — they shape it from now on, except deleting it. */
    @UiPost("/{id}/members/{member}/promote")
    public UiPage promote(@UiValue UserId me, String id, String member) {
        return changed(me, () -> namespaceMemberService.promote(new Namespace(id), me, member), "Not promoted",
                UiToast.success(member + " shapes '" + id + "' now.").title("Admin"));
    }

    /** Makes {@code member} a user of {@code id} again; the creator stays an admin. */
    @UiPost("/{id}/members/{member}/demote")
    public UiPage demote(@UiValue UserId me, String id, String member) {
        return changed(me, () -> namespaceMemberService.demote(new Namespace(id), me, member), "Not demoted",
                UiToast.success(member + " uses '" + id + "' now — chat and running workflows.").title("User"));
    }

    private UiPage changed(UserId me, Runnable change, String refusedTitle, UiToast done) {
        try {
            change.run();
        } catch (IllegalArgumentException e) {
            return page(me).toast(UiToast.error(e.getMessage()).title(refusedTitle));
        }
        return page(me).toast(done);
    }

    /** The caller leaves {@code id}; leaving the current namespace lands in the one the address serves. */
    public NamespaceLanding leave(UserId me, String id) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return NamespaceLanding.show(page(me).toast(UiToast.error(e.getMessage()).title("Not left")));
        }
        return afterLeaving(me, namespace, () -> page(me).toast(left(id)));
    }

    /** Only its creator may delete a namespace. */
    public NamespaceLanding delete(UserId me, String id) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return NamespaceLanding.show(page(me).toast(UiToast.error(e.getMessage()).title("Not deleted")));
        }
        return afterLeaving(me, namespace, () -> page(me).toast(deleted(id)));
    }

    /**
     * Out of the current namespace the one the address serves is entered — a brand's own, else the default one.
     * Out of another one nothing changes but the screen.
     */
    private NamespaceLanding afterLeaving(UserId me, Namespace left, Supplier<Object> shown) {
        return left.equals(offer.current()) ? enter(me, offer.landing()) : NamespaceLanding.show(shown.get());
    }

    /** Remembered on the user for the next session and the next restart; the browser session is the web layer's. */
    private NamespaceLanding enter(UserId me, Namespace namespace) {
        userService.selectNamespace(me, namespace);
        return NamespaceLanding.enter(namespace);
    }

    static UiToast invited(Email invitee, NamespaceRole role, String id) {
        String may = role == NamespaceRole.ADMIN ? "may now shape" : "may now work in";
        return UiToast.success(invitee + " " + may + " '" + id + "'.").title("Invited");
    }

    static UiToast left(String id) {
        return UiToast.success("You are no longer a member of '" + id + "'.").title("Left");
    }

    static UiToast deleted(String id) {
        return UiToast.success("Namespace '" + id + "' and everything in it are gone.").title("Deleted");
    }

    private static UiPatch dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(id))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
