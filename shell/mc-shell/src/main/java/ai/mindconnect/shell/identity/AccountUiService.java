package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The viewer's own account: who they are signed in as and the API tokens they issued. */
@UiEndpoint(name = "Account", value = AccountUiService.PAGE)
public class AccountUiService {

    public static final String PAGE = "/shell/account";
    public static final String ISSUED_SECRET_ID = "account-issued-secret";

    private static final String FORM_ID = "account-token-form";

    private final ShellApiTokenService tokens;

    public AccountUiService(ShellApiTokenService tokens) {
        this.tokens = tokens;
    }

    @UiGet
    public UiPage account(@UiValue ShellViewer viewer) {
        return page(viewer, Optional.empty());
    }

    @UiPost("/tokens")
    public UiPage issue(@UiValue ShellViewer viewer, Map<String, Object> form) {
        Object name = form.get("name");
        if (name == null || name.toString().isBlank()) {
            UiPage refused = page(viewer, Optional.empty());
            refused.setToasts(List.of(UiToast.error("A token needs a name")));
            return refused;
        }
        return page(viewer, Optional.of(tokens.issue(viewer, name.toString())));
    }

    @UiPost("/tokens/{id}/revoke")
    public UiPage revoke(@UiValue ShellViewer viewer, String id) {
        tokens.revoke(viewer, id);
        return page(viewer, Optional.empty());
    }

    private UiPage page(ShellViewer viewer, Optional<ShellApiTokenService.Issued> issued) {
        UiStack account = UiStack.of("account")
                .child(UiDetail.of("account-viewer", "Signed in as")
                        .field(UiField.text("id", "User", viewer.id()))
                        .field(UiField.text("name", "Name", viewer.name())));
        issued.ifPresent(token -> account.child(UiDetail.of("account-issued", "Token \"" + token.token().name() + "\"")
                .field(UiField.text(ISSUED_SECRET_ID, "Secret", token.secret())
                        .hint("Copy it now. It is not shown again."))));
        account.child(tokenTable(viewer)).child(UiForm.of(FORM_ID, "New API token")
                .field(UiField.text("name", "Name", null).asEditable().asRequired()
                        .placeholder("What the token is for"))
                .action(UiAction.primary("issue-token", "Issue").onClick(UiTrigger.api("POST", PAGE + "/tokens", FORM_ID))));
        return UiPage.of(PAGE, account);
    }

    private UiTable tokenTable(ShellViewer viewer) {
        UiTable table = UiTable.of("account-tokens", "API tokens")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("hint", "Starts with"))
                .column(UiTable.Column.text("created", "Issued"))
                .rowAction(UiAction.danger("revoke", "Revoke").confirm("Revoke this token?")
                        .onClick(UiTrigger.api("POST", PAGE + "/tokens/{id}/revoke")));
        for (ShellApiToken token : tokens.list(viewer)) {
            table.row(Map.of("id", token.id(), "name", token.name(), "hint", token.hint() + "…",
                    "created", token.createdAt().toString()));
        }
        if (table.getRows().isEmpty()) {
            return table.headerExtra(UiText.of("account-no-tokens", "None yet"));
        }
        return table;
    }
}
