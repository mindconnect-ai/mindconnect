package ai.mindconnect.agent.api.service.namespace;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.profile.VariableView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The namespaces a caller works in: listed, made, selected as the one a request works in that names none, left, deleted,
 * and the variables of one, which its admins set and nobody reads back. A namespace the caller is not in is
 * answered like one that does not exist. Members, groups and grants of a namespace are the access API's.
 */
public final class NamespaceApiService {

    private final ManagementRuntime runtime;

    public NamespaceApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<NamespaceView> getNamespaces() {
        return namespaces().forUser(caller()).stream().map(this::view).toList();
    }

    public NamespaceView getNamespace(String id) {
        return view(own(id));
    }

    /** Only whom the installation lets create namespaces makes one; they are its creator and first admin. */
    public NamespaceView create(NewNamespace wanted) {
        runtime.accessGuard().require(AccessAction.MANAGE, AccessResource.Namespace.toBeCreated());
        return view(namespaces().create(wanted.id(), wanted.displayName(), caller()));
    }

    public NamespaceView select(String id) {
        NamespaceDefinition chosen = own(id);
        runtime.userService().selectNamespace(caller(), chosen.id());
        return view(chosen);
    }

    public void leave(String id) {
        NamespaceDefinition left = own(id);
        namespaces().leave(left.id(), caller());
        selectDefaultInsteadOf(left.id());
    }

    /** Removes the namespace with everything every store keeps for it; only its creator may. */
    public void delete(String id) {
        NamespaceDefinition deleted = own(id);
        namespaces().delete(deleted.id(), caller());
        selectDefaultInsteadOf(deleted.id());
    }

    /** Who had selected a namespace they are no longer in works in the default one from then on. */
    private void selectDefaultInsteadOf(Namespace gone) {
        if (selected().filter(gone::equals).isPresent()) {
            runtime.userService().selectNamespace(caller(), namespaces().defaultNamespace());
        }
    }

    public List<VariableView> getVariables(String id) {
        NamespaceDefinition namespace = own(id);
        if (!namespace.isAdmin(actor())) {
            throw new RequestRefusedException(RequestRefusedException.Reason.FORBIDDEN,
                    "Only an admin of '" + id + "' reads its variables");
        }
        return namespace.environment().keySet().stream().sorted().map(VariableView::new).toList();
    }

    public VariableView putVariable(String id, String name, String value) {
        namespaces().putVariable(own(id).id(), caller(), name, value);
        return new VariableView(name);
    }

    public void removeVariable(String id, String name) {
        if (namespaces().removeVariable(own(id).id(), caller(), name).isEmpty()) {
            throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such variable: " + name);
        }
    }

    private NamespaceView view(NamespaceDefinition namespace) {
        NamespaceService namespaceService = namespaces();
        boolean openDefault = namespace.id().equals(namespaceService.defaultNamespace())
                && namespaceService.defaultIsOpen();
        return new NamespaceView(namespace.id().value(), namespace.label(),
                openDefault ? "everyone" : roleIn(namespace),
                openDefault ? null : namespace.admins().size() + namespace.users().size(), namespace.createdAt(),
                namespace.id().equals(runtime.scope().namespace()),
                selected().filter(namespace.id()::equals).isPresent());
    }

    private String roleIn(NamespaceDefinition namespace) {
        Actor me = actor();
        if (namespace.isCreator(me)) return "creator";
        return namespace.role(me).map(role -> role == NamespaceRole.ADMIN ? "admin" : "user").orElse(null);
    }

    private NamespaceDefinition own(String id) {
        return namespaces().forUser(caller()).stream().filter(namespace -> namespace.id().value().equals(id))
                .findFirst().orElseThrow(() -> new RequestRefusedException(
                        RequestRefusedException.Reason.NOT_FOUND, "No such namespace: " + id));
    }

    private Optional<Namespace> selected() {
        return runtime.userService().activeNamespace(caller());
    }

    private Actor actor() {
        return namespaces().actor(caller());
    }

    private UserId caller() {
        return runtime.scope().user();
    }

    private NamespaceService namespaces() {
        return runtime.namespaceService();
    }
}
