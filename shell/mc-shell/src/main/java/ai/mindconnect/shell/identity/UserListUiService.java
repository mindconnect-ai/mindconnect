package ai.mindconnect.shell.identity;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiTable;

import java.util.LinkedHashMap;
import java.util.Map;

/** The people who have signed in to this installation. */
@UiEndpoint(name = "UserList", value = UserListUiService.PAGE)
public class UserListUiService {

    public static final String PAGE = "/shell/users";

    private final ShellUserService users;

    public UserListUiService(ShellUserService users) {
        this.users = users;
    }

    @UiGet
    public UiPage users() {
        UiTable table = UiTable.of("users", "People")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("id", "User"))
                .column(UiTable.Column.text("email", "E-mail"))
                .column(UiTable.Column.text("lastSignIn", "Last sign-in"));
        for (ShellUser user : users.users()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.id());
            row.put("name", user.name());
            row.put("email", user.email() == null ? "" : user.email());
            row.put("lastSignIn", user.lastSignIn().toString());
            table.row(row);
        }
        return UiPage.of(PAGE, table);
    }
}
