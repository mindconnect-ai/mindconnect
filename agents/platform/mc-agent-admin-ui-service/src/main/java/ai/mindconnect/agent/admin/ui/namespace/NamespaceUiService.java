package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.api.service.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.common.EnvironmentVariableComponent;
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
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.UserRepository;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Namespaces screen and header switcher: switching, creating, leaving and deleting namespaces, their members and
 * variables. Entering another namespace answers with a navigation to the agents list, whose shell is drawn anew.
 */
@UiEndpoint(name = "Namespace", value = NamespaceListPage.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class NamespaceUiService {

    public static final String AFTER_SWITCH = "/admin/api/agents";
    public static final String CREATE_DIALOG_ID = "namespace-create-dialog";
    static final String ENVIRONMENT_DIALOG_ID = "namespace-environment-dialog";
    static final String ENVIRONMENT_FORM_ID = "namespace-environment-form";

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

    @UiPost("/switch/{id}")
    public UiResponse switchTo(@UiValue UserId me, String id) {
        Namespace target;
        try {
            target = new Namespace(id);
        } catch (IllegalArgumentException e) {
            target = null;
        }
        if (target == null || !namespaceService.canAccess(me, target)) {
            return notSwitched("'" + id + "' is not one of your namespaces.");
        }
        if (!offer.serves(target)) {
            return notSwitched("This address does not serve '" + id + "'. Open it under the address it belongs to.");
        }
        return enter(me, target);
    }

    private static UiResponse notSwitched(String reason) {
        return UiResponse.patch(UiPatch.of().toast(UiToast.error(reason).title("Not switched")));
    }

    @UiGet("/new")
    public UiPatch newNamespace(@UiValue UserId me) {
        if (!personal.mayCreate(me)) {
            return UiPatch.of().toast(UiToast.error(PersonalNamespace.NOT_A_CREATOR).title("Not created"));
        }
        return DialogPatch.open(CREATE_DIALOG_ID, "New namespace", NamespaceListPage.createForm(null));
    }

    @UiPost
    public UiResponse create(@UiValue UserId me, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        NamespaceDefinition created;
        try {
            created = personal.create(me, body.str("id"), body.str("displayName"), offer.brand().orElse(null));
        } catch (IllegalArgumentException e) {
            return UiResponse.patch(DialogPatch.open(CREATE_DIALOG_ID, "New namespace",
                    NamespaceListPage.createForm(e.getMessage())));
        }
        return enter(me, created.id());
    }

    @UiPost("/personal")
    public UiResponse createPersonal(@UiValue UserId me) {
        return personal.create(me, offer.brand().orElse(null))
                .map(created -> enter(me, created.id()))
                .orElseGet(() -> UiResponse.page(page(me).toast(UiToast.error(
                        "There is no namespace of your own to create here: you have one, or its name is taken.")
                        .title("Not created"))));
    }

    @UiGet("/{id}/environment/new")
    public UiPatch newVariable(@UiValue UserId me, String id) {
        return namespaceService.findNamespace(new Namespace(id))
                .filter(ns -> ns.isAdmin(namespaceService.actor(me)))
                .map(ns -> variableDialog(id, ns.label(), null))
                .orElseGet(() -> UiPatch.of().toast(UiToast.error("Only an admin of '" + id + "' sets its variables.")
                        .title("Not yours to configure")));
    }

    @UiPost("/{id}/environment")
    public UiPatch addVariable(@UiValue UserId me, String id, Map<String, Object> raw) {
        Namespace namespace = new Namespace(id);
        FormBody body = new FormBody(raw);
        String name = EnvironmentVariableComponent.submittedName(body);
        NamespaceDefinition updated;
        try {
            updated = namespaceService.putVariable(namespace, me, name, body.str("value"));
        } catch (IllegalArgumentException e) {
            return variableDialog(id, id, e.getMessage());
        }
        return EnvironmentVariableComponent.saved(ENVIRONMENT_DIALOG_ID,
                EnvironmentVariableComponent.namespaceTableId(namespace),
                EnvironmentVariableComponent.namespaceTable(updated),
                "Configs in '" + id + "' referring to ${" + name + "} now use this value.");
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
            return EnvironmentVariableComponent.nothingRemoved("'" + id + "' has no variable called " + name + ".");
        }
        return EnvironmentVariableComponent.removed(EnvironmentVariableComponent.namespaceTableId(namespace),
                EnvironmentVariableComponent.namespaceTable(updated),
                "Configs in '" + id + "' referring to ${" + name + "} fall back to the server's value.");
    }

    private static UiPatch variableDialog(String id, String label, String error) {
        return EnvironmentVariableComponent.addDialog(ENVIRONMENT_DIALOG_ID, ENVIRONMENT_FORM_ID,
                "Add variable to " + label, NamespaceRoutes.addVariable(ENVIRONMENT_FORM_ID, id), error);
    }

    @UiPost("/{id}/members")
    public UiPage invite(@UiValue UserId me, String id, Map<String, Object> raw) {
        try {
            return page(me).toast(invite(me, new Namespace(id), new FormBody(raw)));
        } catch (IllegalArgumentException e) {
            return page(me).toast(UiToast.error(e.getMessage()).title("Not invited"));
        }
    }

    public UiToast invite(UserId me, Namespace namespace, FormBody body) {
        NamespaceRole role = NamespaceRole.of(body.str("role"));
        Email invitee = namespaceMemberService.invite(namespace, me, body.str("email"), role);
        String may = role == NamespaceRole.ADMIN ? "may now shape" : "may now work in";
        return UiToast.success(invitee + " " + may + " '" + namespace.value() + "'.").title("Invited");
    }

    @UiDelete("/{id}/members/{member}")
    public UiPage remove(@UiValue UserId me, String id, String member) {
        return changed(me, () -> namespaceMemberService.remove(new Namespace(id), me, member), "Not removed",
                UiToast.success(member + " is no longer in '" + id + "'.").title("Removed"));
    }

    @UiPost("/{id}/members/{member}/promote")
    public UiPage promote(@UiValue UserId me, String id, String member) {
        return changed(me, () -> namespaceMemberService.promote(new Namespace(id), me, member), "Not promoted",
                UiToast.success(member + " shapes '" + id + "' now.").title("Admin"));
    }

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

    @UiPost("/{id}/leave")
    public UiResponse leave(@UiValue UserId me, String id) {
        return leave(me, id, toast -> UiResponse.page(page(me).toast(toast)));
    }

    public UiResponse leave(UserId me, String id, Function<UiToast, UiResponse> screenWith) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.leave(namespace, me);
        } catch (IllegalArgumentException e) {
            return screenWith.apply(UiToast.error(e.getMessage()).title("Not left"));
        }
        return afterLeaving(me, namespace, () -> screenWith.apply(
                UiToast.success("You are no longer a member of '" + id + "'.").title("Left")));
    }

    @UiDelete("/{id}")
    public UiResponse delete(@UiValue UserId me, String id) {
        return delete(me, id, toast -> UiResponse.page(page(me).toast(toast)));
    }

    public UiResponse delete(UserId me, String id, Function<UiToast, UiResponse> screenWith) {
        Namespace namespace = new Namespace(id);
        try {
            namespaceMemberService.delete(namespace, me);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return screenWith.apply(UiToast.error(e.getMessage()).title("Not deleted"));
        }
        return afterLeaving(me, namespace, () -> screenWith.apply(
                UiToast.success("Namespace '" + id + "' and everything in it are gone.").title("Deleted")));
    }

    private UiResponse afterLeaving(UserId me, Namespace left, Supplier<UiResponse> shown) {
        return left.equals(offer.current()) ? enter(me, offer.landing()) : shown.get();
    }

    private UiResponse enter(UserId me, Namespace namespace) {
        userService.selectNamespace(me, namespace);
        return UiResponse.navigate(AFTER_SWITCH);
    }
}
