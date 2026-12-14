package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.route.NamespaceGroupRoutes;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Namespaces screen: the endpoints of a namespace's groups, working in the namespace of the path
 * on behalf of the caller.
 */
@UiEndpoint(name = "NamespaceGroup", value = "/admin/namespaces/{id}/groups",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class NamespaceGroupUiService {

    static final String DIALOG_ID = "namespace-group-dialog";
    static final String FORM_ID = "namespace-group-form";

    private final LocalManagementRuntime runtime;
    private final NamespaceService namespaceService;

    public NamespaceGroupUiService(LocalManagementRuntime runtime, NamespaceService namespaceService) {
        this.runtime = runtime;
        this.namespaceService = namespaceService;
    }

    @UiGet("/new")
    public UiPatch newGroup(@UiValue UserId me, String id) {
        try {
            accessInPathNamespace(me, id).getGroups();
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        return DialogPatch.open(DIALOG_ID, "New group in " + id, form(id, null, Set.of(), null));
    }

    @UiGet("/{group}/edit")
    public UiPatch edit(@UiValue UserId me, String id, String group) {
        Set<Email> members;
        try {
            members = accessInPathNamespace(me, id).getGroups().get(group);
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        if (members == null) {
            return UiPatch.of().toast(UiToast.error("'" + id + "' has no group " + group + ".").title("No such group"));
        }
        return DialogPatch.open(DIALOG_ID, "Members of " + group, form(id, group, members, null));
    }

    @UiPost
    public UiPatch save(@UiValue UserId me, String id, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String group = body.str("name") == null ? null : body.str("name").strip();
        AccessManagement access = accessInPathNamespace(me, id);
        boolean isNew;
        try {
            isNew = !access.getGroups().containsKey(group);
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        try {
            access.setGroupMembers(group, memberAddressesFrom(body.str("members")));
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(DIALOG_ID, isNew ? "New group in " + id : "Members of " + group,
                    form(id, isNew ? null : group, Set.of(), e.getMessage()));
        }
        return changed(access, id).patch(UiPatch.Operation.remove(DIALOG_ID))
                .toast(UiToast.success(isNew ? "Group " + group + " made." : "Members of " + group + " saved.")
                        .title("Group saved"));
    }

    @UiDelete("/{group}")
    public UiPatch delete(@UiValue UserId me, String id, String group) {
        AccessManagement access = accessInPathNamespace(me, id);
        try {
            if (!access.getGroups().containsKey(group)) {
                return UiPatch.of().toast(UiToast.error("'" + id + "' has no group " + group + ".")
                        .title("Not deleted"));
            }
            access.deleteGroup(group);
            return changed(access, id).toast(UiToast.success("Group " + group + " is gone; grants no longer name it.")
                    .title("Group deleted"));
        } catch (AccessDeniedException e) {
            return refused(id);
        }
    }

    private AccessManagement accessInPathNamespace(UserId me, String id) {
        return runtime.in(runtime.scopeSupplier().get().withNamespace(new Namespace(id)).withUser(me))
                .accessManagement();
    }

    private Set<Email> memberAddressesFrom(String text) {
        Set<Email> members = new LinkedHashSet<>();
        if (text == null) return members;
        Arrays.stream(text.split("[,;\\s]+")).filter(entry -> !entry.isBlank())
                .forEach(entry -> members.add(namespaceService.address(entry)));
        return members;
    }

    private static UiPatch changed(AccessManagement access, String id) {
        Namespace namespace = new Namespace(id);
        Map<String, Set<Email>> groups = new TreeMap<>(access.getGroups());
        return UiPatch.of().patch(UiPatch.Operation.replace(NamespaceGroupComponent.tableId(namespace),
                NamespaceGroupComponent.table(namespace, groups)));
    }

    private static UiForm form(String id, String group, Set<Email> members, String error) {
        return NamespaceGroupComponent.form(FORM_ID, group, members, error, NamespaceGroupRoutes.save(FORM_ID, id),
                DialogPatch.close(DIALOG_ID));
    }

    private static UiPatch refused(String id) {
        return UiPatch.of().toast(UiToast.error("Only a manager of '" + id + "' sets its groups.")
                .title("Not yours to configure"));
    }

}
