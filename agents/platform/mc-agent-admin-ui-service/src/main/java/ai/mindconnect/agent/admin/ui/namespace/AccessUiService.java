package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.route.AccessRoutes;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.AccessService;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;

import java.util.List;
import java.util.Map;

/**
 * Who may use a definition of the request's namespace, as a dialog of its own — for the tools and vector
 * stores, whose screens have no edit form to carry the field — and the picker the "Access" field of every
 * form asks for again when it changes. {@code kind} is agents, tools, mcp-servers, vector-stores or skills.
 */
@UiEndpoint(name = "Access", value = AccessUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class AccessUiService {

    public static final String API = "/admin/api/access";

    static final String DIALOG_ID = "access-dialog";
    static final String FORM_ID = "access-form";

    private final DefinitionAccess access;

    public AccessUiService(DefinitionAccess access) {
        this.access = access;
    }

    @UiGet("/{kind}/{name}")
    public UiPatch dialog(String kind, String name) {
        AccessResource what = AccessService.resource(kind, name);
        if (access.openToEveryone()) {
            return UiPatch.of().toast(UiToast.info("This namespace is open: everyone in it manages it, so there is "
                    + "nobody to keep " + name + " from.").title("Open to everyone"));
        }
        List<UiField> fields = access.fields(what, FORM_ID);
        if (fields.isEmpty()) {
            return refused();
        }
        UiForm form = UiForm.of(FORM_ID, null);
        fields.forEach(form::field);
        form.action(UiAction.primary(FORM_ID + "-save", "Save").icon("save")
                        .dispatch("POST", AccessRoutes.SAVE.url(kind, name), FORM_ID))
                .action(UiAction.secondary(FORM_ID + "-cancel", "Cancel").dispatch("POST", AccessRoutes.CLOSE_DIALOG.url()));
        UiDialog dialog = UiDialog.of("Access to " + name, null, form);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    @UiPost("/{kind}/{name}")
    public UiPatch save(String kind, String name, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        try {
            access.save(AccessService.resource(kind, name), body);
        } catch (AccessDeniedException e) {
            return refused();
        } catch (DomainException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not saved"));
        }
        String said = DefinitionAccess.SELECTED.equals(body.str(DefinitionAccess.MODE))
                ? name + " is for the groups and people picked, and the managers."
                : name + " is open to everyone in the namespace.";
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID)).toast(UiToast.success(said).title("Access saved"));
    }

    /** The picker of the form that posted, shown or hidden as its "Access" select now says. */
    @UiPost("/field")
    public UiPatch whoField(Map<String, Object> raw) {
        try {
            return UiPatch.of().patch(UiPatch.Operation.replace(DefinitionAccess.WHO,
                    access.whoField(new FormBody(raw))));
        } catch (AccessDeniedException e) {
            return refused();
        }
    }

    @UiPost("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private static UiPatch refused() {
        return UiPatch.of().toast(UiToast.error("Only a manager of the namespace decides who may use it.")
                .title("Not yours to configure"));
    }
}
