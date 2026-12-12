package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import java.util.Set;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.admin.setup.UserToolAccount;
import ai.mindconnect.agent.admin.ui.component.UserToolListComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The tools the signed-in user keeps in their own account: adding one,
 * changing it, switching it off, taking it away.
 *
 * <p>Adding is two steps on purpose — which tool, then how — because the
 * second question depends on the first: the accounts to choose from are the
 * ones that fit <em>that</em> tool's provider.
 *
 * <p>Everything acts on the caller's own bindings; an id that is not theirs is
 * answered like one that does not exist.
 */
@UiEndpoint(name = "UserTool", value = UserToolListComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class UserToolUiService {

    static final String DIALOG_ID = "user-tool-dialog";

    private final UserToolAccount userToolAccount;

    public UserToolUiService(UserToolAccount userToolAccount) {
        this.userToolAccount = Objects.requireNonNull(userToolAccount, "userToolAccount");
    }

    @UiGet("/new")
    public UiPatch pick() {
        ToolBundles bundles = userToolAccount.bundles();
        if (bundles.isEmpty()) {
            return UiPatch.of().toast(UiToast.info("This installation offers no tools to add.")
                    .title("Nothing to add"));
        }
        return dialog("Add tools", UserToolListComponent.pickForm(bundles, null));
    }

    /** One single tool gets the full form; a set or several picks land as one row per pick. */
    @UiPost("/new")
    public UiPatch configure(@UiValue UserId me, Map<String, Object> raw) {
        ToolBundles bundles = userToolAccount.bundles();
        List<String> picks = new FormBody(raw).strList("picks").stream()
                .filter(key -> bundles.find(key).isPresent()).toList();
        if (picks.isEmpty()) {
            return dialog("Add tools", UserToolListComponent.pickForm(bundles, "Pick something from the list."));
        }
        if (picks.size() == 1 && !ToolBundles.isSet(picks.get(0))) {
            String toolName = bundles.expand(picks).get(0);
            return dialog("Add " + toolName, UserToolListComponent.form(toolName,
                    userToolAccount.connectionSpecOf(toolName), userToolAccount.connectionsFor(me, toolName), null, null));
        }
        List<String> names = picks.stream().map(this::nameOf).toList();
        Optional<ConnectionSpec> shared = sharedSpec(names);
        return dialog("Add to your account", UserToolListComponent.bundleForm(names, bundles, shared,
                shared.isPresent() ? userToolAccount.connectionsFor(me, names.get(0)) : List.of(), null));
    }

    /** Several at once, one row each; a name already in the account is left as it is. */
    @UiPost("/add-many")
    public UiPatch addMany(@UiValue UserId me, Map<String, Object> raw) {
        UserToolService service = userToolAccount.service().orElse(null);
        FormBody body = new FormBody(raw);
        String picked = body.str("picks");
        List<String> names = picked == null ? List.of()
                : java.util.Arrays.stream(picked.split(",")).map(String::strip)
                        .filter(userToolAccount::isKnown).toList();
        if (service == null || names.isEmpty()) {
            return UiPatch.of().toast(UiToast.error("Nothing to add.").title("Nothing added"));
        }
        Set<String> present = new java.util.HashSet<>();
        userToolAccount.of(me).forEach(tool -> present.add(tool.effectiveName()));
        int added = 0;
        for (String name : names) {
            if (!present.add(name)) continue;
            service.create(me, NewUserTool.of(name)
                    .withParams(params(body))
                    .withNeedsApproval(body.bool("needsApproval"))
                    .withMembers(members(body, name)));
            added++;
        }
        int skipped = names.size() - added;
        return refreshed(me).toast(UiToast.success(added + (added == 1 ? " entry is" : " entries are")
                        + " in your chats from the next message on."
                        + (skipped == 0 ? "" : " " + skipped + " you already had."))
                .title("Added"));
    }

    /**
     * The members of set {@code key} as the two checkbox groups left them: a
     * tool not ticked under "Tools in it" is out, one ticked under "Ask me
     * before" asks. Tools of other sets in the same form are not this set's.
     */
    private Map<String, UserTool.Member> members(FormBody body, String key) {
        if (!ToolBundles.isSet(key)) return Map.of();
        Set<String> in = new java.util.HashSet<>(body.strList("members"));
        Set<String> asks = new java.util.HashSet<>(body.strList("asks"));
        Map<String, UserTool.Member> members = new java.util.LinkedHashMap<>();
        for (String tool : userToolAccount.membersOf(key)) {
            boolean enabled = in.isEmpty() || in.contains(tool);   // no group rendered at all: everything in
            Boolean ask = asks.contains(tool) ? Boolean.TRUE : null;
            if (!enabled || ask != null) members.put(tool, new UserTool.Member(enabled, ask));
        }
        return members;
    }

    private String rowName(UserTool tool) {
        return ToolBundles.isSet(tool.toolName()) ? userToolAccount.bundles().label(tool.toolName()) : tool.effectiveName();
    }

    private String nameOf(String pick) {
        return ToolBundles.isSet(pick) ? pick : userToolAccount.bundles().expand(List.of(pick)).get(0);
    }

    /** The one connection kind all of them run on — or empty, when they differ or need none. */
    private Optional<ConnectionSpec> sharedSpec(List<String> names) {
        Set<String> providers = new java.util.HashSet<>();
        Optional<ConnectionSpec> first = Optional.empty();
        for (String name : names) {
            Optional<ConnectionSpec> spec = userToolAccount.connectionSpecOf(name);
            if (spec.isEmpty()) return Optional.empty();
            providers.add(spec.get().provider());
            if (first.isEmpty()) first = spec;
        }
        return providers.size() == 1 ? first : Optional.empty();
    }

    /** Under {@code /add/...}: a tool name and a user-tool id are both one path segment. */
    @UiPost("/add/{toolName}")
    public UiPatch add(@UiValue UserId me, String toolName,
                       Map<String, Object> raw) {
        UserToolService service = userToolAccount.service().orElse(null);
        if (service == null || !userToolAccount.isKnown(toolName)) {
            return UiPatch.of().toast(UiToast.error("No such tool: " + toolName).title("Nothing added"));
        }
        FormBody body = new FormBody(raw);
        try {
            UserTool created = service.create(me, NewUserTool.of(toolName)
                    .withAlias(body.str("alias"))
                    .withDescription(body.str("description"))
                    .withParams(params(body))
                    .withNeedsApproval(body.bool("needsApproval")));
            return refreshed(me).toast(UiToast.success(
                            "\"" + created.effectiveName() + "\" is in your chats from the next message on.")
                    .title("Tool added"));
        } catch (IllegalArgumentException e) {
            return dialog("Add " + toolName, UserToolListComponent.form(toolName,
                    userToolAccount.connectionSpecOf(toolName), userToolAccount.connectionsFor(me, toolName),
                    null, e.getMessage()));
        }
    }

    @UiGet("/{id}/edit")
    public UiPatch edit(@UiValue UserId me, String id) {
        return userToolAccount.find(me, UserToolId.of(id))
                .map(tool -> dialog("Edit " + rowName(tool), UserToolListComponent.form(
                        tool.toolName(), userToolAccount.connectionSpecOf(tool.toolName()),
                        userToolAccount.connectionsFor(me, tool.toolName()), tool, null, userToolAccount.bundles())))
                .orElseGet(() -> UiPatch.of().toast(gone()));
    }

    @UiPost("/{id}")
    public UiPatch update(@UiValue UserId me, String id,
                          Map<String, Object> raw) {
        UserTool stored = userToolAccount.find(me, UserToolId.of(id)).orElse(null);
        UserToolService service = userToolAccount.service().orElse(null);
        if (stored == null || service == null) {
            return UiPatch.of().toast(gone());
        }
        FormBody body = new FormBody(raw);
        try {
            service.update(me, stored.id(), UserToolChange.of(stored)
                    .withAlias(body.str("alias"))
                    .withDescription(body.str("description"))
                    .withParams(params(body))
                    .withNeedsApproval(body.bool("needsApproval")));
            if (ToolBundles.isSet(stored.toolName())) {
                service.updateMembers(me, stored.id(), members(body, stored.toolName()));
            }
            return refreshed(me).toast(UiToast.success("Saved.").title(stored.effectiveName()));
        } catch (IllegalArgumentException e) {
            return dialog("Edit " + stored.effectiveName(), UserToolListComponent.form(
                    stored.toolName(), userToolAccount.connectionSpecOf(stored.toolName()),
                    userToolAccount.connectionsFor(me, stored.toolName()), stored, e.getMessage()));
        }
    }

    @UiPost("/{id}/toggle")
    public UiPatch toggle(@UiValue UserId me, String id) {
        UserTool stored = userToolAccount.find(me, UserToolId.of(id)).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        boolean nowOn = !stored.offered();
        userToolAccount.service().ifPresent(service -> service.setEnabled(me, stored.id(), nowOn));
        return refreshed(me).toast(UiToast.success("\"" + stored.effectiveName() + "\" is now "
                + (nowOn ? "offered in your chats." : "out of your chats.")).title("Changed"));
    }

    @UiDelete("/{id}")
    public UiPatch remove(@UiValue UserId me, String id) {
        UserTool stored = userToolAccount.find(me, UserToolId.of(id)).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        userToolAccount.service().ifPresent(service -> service.delete(me, stored.id()));
        return refreshed(me).toast(UiToast.success("\"" + stored.effectiveName() + "\" is gone from your chats.")
                .title("Removed"));
    }

    @UiPost("/dialog/close")
    public UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    /**
     * The account the form chose, as a pinned parameter. Empty means "follow my
     * default", which is stored as no pin at all rather than as the default's
     * key — so changing the default later moves this tool with it.
     */
    private static Map<String, Object> params(FormBody body) {
        String account = body.str("account");
        return account == null || account.isBlank() ? Map.of() : Map.of("account", account.strip());
    }

    private UiPatch refreshed(UserId user) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.replace(UserToolListComponent.TABLE_ID,
                        UserToolListComponent.table(rows(user), !userToolAccount.catalogue().isEmpty())));
    }

    /** What users may add here, as {@link UserToolAccount#catalogue()} answers it. */
    public Map<String, Set<String>> catalogue() {
        return userToolAccount.catalogue();
    }

    /** Whether this host keeps a user's own tools at all. */
    public boolean available() {
        return userToolAccount.available();
    }

    public List<UserToolListComponent.Row> rows(UserId user) {
        return userToolAccount.of(user).stream().map(tool -> {
            Optional<ConnectionSpec> spec = userToolAccount.connectionSpecOf(tool.toolName());
            List<Connection> available = userToolAccount.connectionsFor(user, tool.toolName());
            String pinned = UserToolListComponent.pinnedAccount(tool);
            Optional<Connection> account = pinned == null
                    ? available.stream().filter(Connection::isDefault).findFirst()
                    : available.stream().filter(c -> c.key().equals(pinned)).findFirst();
            if (ToolBundles.isSet(tool.toolName())) {
                List<String> members = userToolAccount.membersOf(tool.toolName());
                return new UserToolListComponent.Row(tool, spec, account, userToolAccount.bundles().label(tool.toolName()),
                        members.size() + " tools");
            }
            return new UserToolListComponent.Row(tool, spec, account);
        }).toList();
    }

    private static UiPatch dialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private static UiToast gone() {
        return UiToast.info("That tool is not in your account any more.").title("Nothing to change");
    }

}
