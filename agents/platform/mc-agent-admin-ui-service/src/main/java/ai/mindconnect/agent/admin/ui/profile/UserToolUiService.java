package ai.mindconnect.agent.admin.ui.profile;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * Profile page, Tools tab: adds, changes, switches off and removes the user's own tools, adding in
 * two steps (which tool, then how).
 */
@UiEndpoint(name = "UserTool", value = UserToolListComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class UserToolUiService {

    static final String DIALOG_ID = "user-tool-dialog";

    private final ManagementRuntime runtime;

    public UserToolUiService(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    @UiGet("/new")
    public UiPatch pick() {
        ToolBundles bundles = userToolCatalogue().getBundles();
        if (bundles.isEmpty()) {
            return UiPatch.of().toast(UiToast.info("This installation offers no tools to add.")
                    .title("Nothing to add"));
        }
        return DialogPatch.open(DIALOG_ID, "Add tools", UserToolListComponent.pickForm(bundles, null));
    }

    @UiPost("/new")
    public UiPatch configure(@UiValue UserId me, Map<String, Object> raw) {
        ToolBundles bundles = userToolCatalogue().getBundles();
        List<String> picks = new FormBody(raw).strList("picks").stream()
                .filter(key -> bundles.find(key).isPresent()).toList();
        if (picks.isEmpty()) {
            return DialogPatch.open(DIALOG_ID, "Add tools", UserToolListComponent.pickForm(bundles,
                    "Pick something from the list."));
        }
        if (picks.size() == 1 && !ToolBundles.isSet(picks.get(0))) {
            String toolName = bundles.expand(picks).get(0);
            return DialogPatch.open(DIALOG_ID, "Add " + toolName, UserToolListComponent.form(toolName,
                    userToolCatalogue().findConnectionSpec(toolName), connectionsFor(me, toolName), null, null));
        }
        List<String> names = picks.stream().map(this::nameOf).toList();
        Optional<ConnectionSpec> shared = sharedSpec(names);
        return DialogPatch.open(DIALOG_ID, "Add to your account", UserToolListComponent.bundleForm(names, bundles, shared,
                shared.isPresent() ? connectionsFor(me, names.get(0)) : List.of(), null));
    }

    @UiPost("/add-many")
    public UiPatch addMany(@UiValue UserId me, Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        String picked = body.str("picks");
        List<String> names = picked == null ? List.of()
                : java.util.Arrays.stream(picked.split(",")).map(String::strip)
                        .filter(userToolCatalogue()::contains).toList();
        if (userToolService().isEmpty() || names.isEmpty()) {
            return UiPatch.of().toast(UiToast.error("Nothing to add.").title("Nothing added"));
        }
        Set<String> present = new java.util.HashSet<>();
        toolsOf(me).forEach(tool -> present.add(tool.effectiveName()));
        int added = 0;
        for (String name : names) {
            if (!present.add(name)) continue;
            userToolService().orElseThrow().create(me, NewUserTool.of(name)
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

    private Map<String, UserTool.Member> members(FormBody body, String key) {
        if (!ToolBundles.isSet(key)) return Map.of();
        Set<String> in = new java.util.HashSet<>(body.strList("members"));
        Set<String> asks = new java.util.HashSet<>(body.strList("asks"));
        Map<String, UserTool.Member> members = new java.util.LinkedHashMap<>();
        for (String tool : userToolCatalogue().getMembers(key)) {
            boolean enabled = in.isEmpty() || in.contains(tool);
            Boolean ask = asks.contains(tool) ? Boolean.TRUE : null;
            if (!enabled || ask != null) members.put(tool, new UserTool.Member(enabled, ask));
        }
        return members;
    }

    private String rowName(UserTool tool) {
        return ToolBundles.isSet(tool.toolName()) ? userToolCatalogue().getBundles().label(tool.toolName()) : tool.effectiveName();
    }

    private String nameOf(String pick) {
        return ToolBundles.isSet(pick) ? pick : userToolCatalogue().getBundles().expand(List.of(pick)).get(0);
    }

    private Optional<ConnectionSpec> sharedSpec(List<String> names) {
        Set<String> providers = new java.util.HashSet<>();
        Optional<ConnectionSpec> first = Optional.empty();
        for (String name : names) {
            Optional<ConnectionSpec> spec = userToolCatalogue().findConnectionSpec(name);
            if (spec.isEmpty()) return Optional.empty();
            providers.add(spec.get().provider());
            if (first.isEmpty()) first = spec;
        }
        return providers.size() == 1 ? first : Optional.empty();
    }

    @UiPost("/add/{toolName}")
    public UiPatch add(@UiValue UserId me, String toolName,
                       Map<String, Object> raw) {
        if (userToolService().isEmpty() || !userToolCatalogue().contains(toolName)) {
            return UiPatch.of().toast(UiToast.error("No such tool: " + toolName).title("Nothing added"));
        }
        FormBody body = new FormBody(raw);
        try {
            UserTool created = userToolService().orElseThrow().create(me, NewUserTool.of(toolName)
                    .withAlias(body.str("alias"))
                    .withDescription(body.str("description"))
                    .withParams(params(body))
                    .withNeedsApproval(body.bool("needsApproval")));
            return refreshed(me).toast(UiToast.success(
                            "\"" + created.effectiveName() + "\" is in your chats from the next message on.")
                    .title("Tool added"));
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(DIALOG_ID, "Add " + toolName, UserToolListComponent.form(toolName,
                    userToolCatalogue().findConnectionSpec(toolName), connectionsFor(me, toolName),
                    null, e.getMessage()));
        }
    }

    @UiGet("/{id}/edit")
    public UiPatch edit(@UiValue UserId me, String id) {
        return findTool(me, UserToolId.of(id))
                .map(tool -> DialogPatch.open(DIALOG_ID, "Edit " + rowName(tool), UserToolListComponent.form(
                        tool.toolName(), userToolCatalogue().findConnectionSpec(tool.toolName()),
                        connectionsFor(me, tool.toolName()), tool, null, userToolCatalogue().getBundles())))
                .orElseGet(() -> UiPatch.of().toast(gone()));
    }

    @UiPost("/{id}")
    public UiPatch update(@UiValue UserId me, String id,
                          Map<String, Object> raw) {
        UserTool stored = findTool(me, UserToolId.of(id)).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        FormBody body = new FormBody(raw);
        try {
            userToolService().orElseThrow().update(me, stored.id(), UserToolChange.of(stored)
                    .withAlias(body.str("alias"))
                    .withDescription(body.str("description"))
                    .withParams(params(body))
                    .withNeedsApproval(body.bool("needsApproval")));
            if (ToolBundles.isSet(stored.toolName())) {
                userToolService().orElseThrow().updateMembers(me, stored.id(), members(body, stored.toolName()));
            }
            return refreshed(me).toast(UiToast.success("Saved.").title(stored.effectiveName()));
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(DIALOG_ID, "Edit " + stored.effectiveName(), UserToolListComponent.form(
                    stored.toolName(), userToolCatalogue().findConnectionSpec(stored.toolName()),
                    connectionsFor(me, stored.toolName()), stored, e.getMessage()));
        }
    }

    @UiPost("/{id}/toggle")
    public UiPatch toggle(@UiValue UserId me, String id) {
        UserTool stored = findTool(me, UserToolId.of(id)).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        boolean nowOn = !stored.offered();
        if (nowOn) {
            userToolService().orElseThrow().setEnabled(me, stored.id(), true);
        } else {
            userToolService().orElseThrow().setEnabled(me, stored.id(), false);
        }
        return refreshed(me).toast(UiToast.success("\"" + stored.effectiveName() + "\" is now "
                + (nowOn ? "offered in your chats." : "out of your chats.")).title("Changed"));
    }

    @UiDelete("/{id}")
    public UiPatch remove(@UiValue UserId me, String id) {
        UserTool stored = findTool(me, UserToolId.of(id)).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        userToolService().orElseThrow().delete(me, stored.id());
        return refreshed(me).toast(UiToast.success("\"" + stored.effectiveName() + "\" is gone from your chats.")
                .title("Removed"));
    }

    private static Map<String, Object> params(FormBody body) {
        String account = body.str("account");
        return account == null || account.isBlank() ? Map.of() : Map.of("account", account.strip());
    }

    private UiPatch refreshed(UserId user) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.replace(UserToolListComponent.TABLE_ID,
                        UserToolListComponent.table(rows(user), !userToolCatalogue().getTools().isEmpty())));
    }

    public Map<String, Set<String>> catalogue() {
        return userToolCatalogue().getTools();
    }

    public boolean available() {
        return userToolService().isPresent();
    }

    public List<UserToolListComponent.Row> rows(UserId user) {
        return toolsOf(user).stream().map(tool -> {
            Optional<ConnectionSpec> spec = userToolCatalogue().findConnectionSpec(tool.toolName());
            List<Connection> available = connectionsFor(user, tool.toolName());
            String pinned = UserToolListComponent.pinnedAccount(tool);
            Optional<Connection> account = pinned == null
                    ? available.stream().filter(Connection::isDefault).findFirst()
                    : available.stream().filter(c -> c.key().equals(pinned)).findFirst();
            if (ToolBundles.isSet(tool.toolName())) {
                List<String> members = userToolCatalogue().getMembers(tool.toolName());
                return new UserToolListComponent.Row(tool, spec, account, userToolCatalogue().getBundles().label(tool.toolName()),
                        members.size() + " tools");
            }
            return new UserToolListComponent.Row(tool, spec, account);
        }).toList();
    }

    private List<UserTool> toolsOf(UserId user) {
        return userToolService().map(service -> service.getUserTools(user)).orElse(List.of());
    }

    private Optional<UserTool> findTool(UserId user, UserToolId id) {
        return userToolService().flatMap(service -> service.findUserTool(user, id));
    }

    private List<Connection> connectionsFor(UserId user, String toolName) {
        return userToolCatalogue().findConnectionSpec(toolName)
                .flatMap(spec -> runtime.find(ConnectionService.class)
                        .map(service -> service.getConnections(user, spec.provider())))
                .orElse(List.of());
    }

    private Optional<UserToolService> userToolService() {
        return runtime.find(UserToolService.class);
    }

    private UserToolCatalogue userToolCatalogue() {
        return runtime.get(UserToolCatalogue.class);
    }

    private static UiToast gone() {
        return UiToast.info("That tool is not in your account any more.").title("Nothing to change");
    }

}
