package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.route.NamespaceGroupRoutes;
import ai.mindconnect.agent.admin.ui.component.NamespaceGroupComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.api.service.AccessService;
import ai.mindconnect.agent.api.service.Group;
import ai.mindconnect.agent.api.service.GroupEdit;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The groups of a namespace on the namespaces screen. The screen lists namespaces other than the one the
 * request works in, so every call works in the namespace of the path, on behalf of the caller, through
 * {@link AccessService}: it asks the caller to manage that namespace and tells each change to the audit, as
 * the REST API does.
 */
@UiEndpoint(name = "NamespaceGroup", value = "/admin/api/namespaces/{id}/groups",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class NamespaceGroupUiService {

    static final String DIALOG_ID = "namespace-group-dialog";
    static final String FORM_ID = "namespace-group-form";

    private final AccessService access;
    private final NamespaceService namespaceService;

    /** @param access the groups of the request's namespace, and through {@link AccessService#in} of any other */
    public NamespaceGroupUiService(AccessService access, NamespaceService namespaceService) {
        this.access = access;
        this.namespaceService = namespaceService;
    }

    @UiGet("/new")
    public UiPatch newGroup(@UiValue UserId me, String id) {
        try {
            access(me, id).getGroups();
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        return dialog("New group in " + id, form(id, null, Set.of(), null));
    }

    @UiGet("/{group}/edit")
    public UiPatch edit(@UiValue UserId me, String id, String group) {
        Group found;
        try {
            found = access(me, id).getGroup(group);
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (DomainException e) {
            return UiPatch.of().toast(UiToast.error("'" + id + "' has no group " + group + ".").title("No such group"));
        }
        return dialog("Members of " + group, form(id, group, emails(found), null));
    }

    /** Makes the group or replaces its members; a refused name or address keeps the dialog open with the reason. */
    @UiPost
    public UiPatch save(@UiValue UserId me, String id, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String group = body.str("name") == null ? null : body.str("name").strip();
        AccessService access = access(me, id);
        boolean isNew;
        try {
            isNew = access.getGroups().stream().noneMatch(found -> found.name().equals(group));
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        try {
            access.putGroup(group, new GroupEdit(members(body.str("members"))));
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (IllegalArgumentException | DomainException e) {
            return dialog(isNew ? "New group in " + id : "Members of " + group,
                    form(id, isNew ? null : group, Set.of(), e.getMessage()));
        }
        return changed(access, id).patch(UiPatch.Operation.remove(DIALOG_ID))
                .toast(UiToast.success(isNew ? "Group " + group + " made." : "Members of " + group + " saved.")
                        .title("Group saved"));
    }

    @UiDelete("/{group}")
    public UiPatch delete(@UiValue UserId me, String id, String group) {
        AccessService access = access(me, id);
        try {
            access.deleteGroup(group);
            return changed(access, id).toast(UiToast.success("Group " + group + " is gone; grants no longer name it.")
                    .title("Group deleted"));
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (DomainException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not deleted"));
        }
    }

    /** {@code id} only because the class's path names the namespace: the dialog closes whichever it is. */
    @UiPost("/dialog/close")
    public UiPatch closeDialog(String id) {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    /** The namespace of the path seen by the caller, whichever namespace the request itself works in. */
    private AccessService access(UserId me, String id) {
        return access.in(new Namespace(id), me);
    }

    /** Addresses separated by commas, semicolons, blanks or line breaks; a bare name gets the installation's domain. */
    private Set<String> members(String text) {
        Set<String> members = new LinkedHashSet<>();
        if (text == null) return members;
        Arrays.stream(text.split("[,;\\s]+")).filter(entry -> !entry.isBlank())
                .forEach(entry -> members.add(namespaceService.address(entry).value()));
        return members;
    }

    private static Set<Email> emails(Group group) {
        Set<Email> members = new LinkedHashSet<>();
        group.members().forEach(member -> members.add(Email.of(member)));
        return members;
    }

    private static UiPatch changed(AccessService access, String id) {
        Namespace namespace = new Namespace(id);
        Map<String, Set<Email>> groups = new LinkedHashMap<>();
        access.getGroups().forEach(group -> groups.put(group.name(), emails(group)));
        return UiPatch.of().patch(UiPatch.Operation.replace(NamespaceGroupComponent.tableId(namespace),
                NamespaceGroupComponent.table(namespace, groups)));
    }

    private static UiForm form(String id, String group, Set<Email> members, String error) {
        return NamespaceGroupComponent.form(FORM_ID, group, members, error, NamespaceGroupRoutes.save(FORM_ID, id),
                NamespaceGroupRoutes.closeDialog(id));
    }

    private static UiPatch refused(String id) {
        return UiPatch.of().toast(UiToast.error("Only a manager of '" + id + "' sets its groups.")
                .title("Not yours to configure"));
    }

    private static UiPatch dialog(String title, UiForm body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }
}
