package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.NamespaceGroups;
import ai.mindconnect.adminui.ui.page.NamespacesPage;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The groups of a namespace on the namespaces screen. The screen lists namespaces other than the one the
 * request works in, so every call works in the namespace of the path, on behalf of the caller, through the
 * runtime's {@link AccessManagement}: it asks the caller to manage that namespace and tells each change to
 * the audit, as the REST API's does.
 */
@RestController
@RequestMapping(NamespacesPage.API + "/{id}/groups")
public class NamespaceGroupUiController {

    static final String DIALOG_ID = "namespace-group-dialog";
    static final String FORM_ID = "namespace-group-form";

    private final ManagementRuntime runtime;
    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;

    public NamespaceGroupUiController(ManagementRuntime runtime, NamespaceService namespaceService,
                                      ScopeSupplier scope) {
        this.runtime = runtime;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    @GetMapping("/new")
    public UiPatch newGroup(@CurrentUser UserId me, @PathVariable("id") String id) {
        try {
            access(me, id).getGroups();
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        return dialog("New group in " + id, form(id, null, Set.of(), null));
    }

    @GetMapping("/{group}/edit")
    public UiPatch edit(@CurrentUser UserId me, @PathVariable("id") String id, @PathVariable("group") String group) {
        Map<String, Set<Email>> groups;
        try {
            groups = access(me, id).getGroups();
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        Set<Email> members = groups.get(group);
        if (members == null) {
            return UiPatch.of().toast(UiToast.error("'" + id + "' has no group " + group + ".").title("No such group"));
        }
        return dialog("Members of " + group, form(id, group, members, null));
    }

    /** Makes the group or replaces its members; a refused name or address keeps the dialog open with the reason. */
    @PostMapping
    public UiPatch save(@CurrentUser UserId me, @PathVariable("id") String id, @RequestBody Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String group = body.str("name") == null ? null : body.str("name").strip();
        AccessManagement access = access(me, id);
        boolean isNew;
        try {
            isNew = !access.getGroups().containsKey(group);
        } catch (AccessDeniedException e) {
            return refused(id);
        }
        try {
            access.setGroupMembers(group, members(body.str("members")));
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (IllegalArgumentException e) {
            return dialog(isNew ? "New group in " + id : "Members of " + group,
                    form(id, isNew ? null : group, Set.of(), e.getMessage()));
        }
        return changed(access, id).patch(UiPatch.Operation.remove(DIALOG_ID))
                .toast(UiToast.success(isNew ? "Group " + group + " made." : "Members of " + group + " saved.")
                        .title("Group saved"));
    }

    @DeleteMapping("/{group}")
    public UiPatch delete(@CurrentUser UserId me, @PathVariable("id") String id, @PathVariable("group") String group) {
        AccessManagement access = access(me, id);
        try {
            access.deleteGroup(group);
            return changed(access, id).toast(UiToast.success("Group " + group + " is gone; grants no longer name it.")
                    .title("Group deleted"));
        } catch (AccessDeniedException e) {
            return refused(id);
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not deleted"));
        }
    }

    @PostMapping("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    /** The namespace of the path seen by the caller, whichever namespace the request itself works in. */
    private AccessManagement access(UserId me, String id) {
        return runtime.in(scope.get().withNamespace(new Namespace(id)).withUser(me)).accessManagement();
    }

    /** Addresses separated by commas, semicolons, blanks or line breaks; a bare name gets the installation's domain. */
    private Set<Email> members(String text) {
        Set<Email> members = new LinkedHashSet<>();
        if (text == null) return members;
        Arrays.stream(text.split("[,;\\s]+")).filter(entry -> !entry.isBlank())
                .forEach(entry -> members.add(namespaceService.address(entry)));
        return members;
    }

    private static UiPatch changed(AccessManagement access, String id) {
        Namespace namespace = new Namespace(id);
        return UiPatch.of().patch(UiPatch.Operation.replace(NamespaceGroups.tableId(namespace),
                NamespaceGroups.table(namespace, access.getGroups(), NamespacesPage.API)));
    }

    private static UiForm form(String id, String group, Set<Email> members, String error) {
        String base = NamespacesPage.API + "/" + id + "/groups";
        return NamespaceGroups.form(FORM_ID, group, members, error, base, base + "/dialog/close");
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
