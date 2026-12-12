package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.admin.ui.route.ProfileRoutes;
import ai.mindconnect.agent.admin.ui.route.ProfileNamespaceRoutes;
import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.admin.ui.route.ApiTokenRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.admin.ui.common.EnvironmentVariableComponent;
import ai.mindconnect.agent.admin.ui.namespace.InviteFormComponent;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.user.domain.ApiToken;
import ai.mindconnect.user.domain.User;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The signed-in user's own page at {@code /admin/profile}: account, API
 * tokens, namespaces, variables and tool setup.
 *
 * <p>A token's secret is shown once, in {@link #secretView}; the list knows
 * only its start. Without authentication the page says so, because a token
 * that seems to work there proves nothing about the installation it is meant for.
 */
class ProfilePage {

    public static final String TOKENS_ID = "api-tokens";
    public static final String NAMESPACES_ID = "profile-namespaces";
    static final String INVITE_FORM_ID = "namespace-invite-form";
    public static final String ENVIRONMENT_ID = "profile-environment";
    public static final String NAMESPACE_ENVIRONMENT_ID = "profile-namespace-variables";
    public static final String TIME_ZONE_FORM_ID = "profile-time-zone";

    public static final String AUTH_OFF_NOTE = "Authentication is off on this installation: the API answers every "
            + "request as the dev user, with or without a token. A token only protects anything where "
            + "authentication is on (mindconnect.auth.enabled).";

    static final String NEW_TOKEN_FORM_ID = "api-token-form";

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private final UserId userId;
    private final Actor me;
    private final User user;
    private final String displayName;
    private final String email;
    private final List<ApiToken> tokens;
    private final boolean authEnabled;
    private final List<NamespaceDefinition> namespaces;
    private final Namespace defaultNamespace;
    private final boolean defaultOpen;
    private final Namespace active;
    private final List<ConnectionListComponent.Card> connections;
    private final boolean connectionStore;
    private final List<UserToolListComponent.Row> userTools;
    private final Map<String, java.util.Set<String>> toolCatalogue;
    private final boolean userToolStore;
    private ZoneId timeZone;
    private UiNode memoryTab;
    private String section;

    public record Account(UserId userId, Actor me, User user, String displayName, String email,
                          List<ApiToken> tokens, boolean authEnabled) { }

    public record NamespaceChoice(List<NamespaceDefinition> all, Namespace defaultNamespace, boolean defaultOpen,
                                  Namespace active) { }

    public record ToolSetup(List<ConnectionListComponent.Card> connections,
                            boolean connectionStore, List<UserToolListComponent.Row> userTools,
                            Map<String, java.util.Set<String>> catalogue, boolean userToolStore) { }

    public ProfilePage(Account account, NamespaceChoice namespaceChoice, ToolSetup toolSetup) {
        this.userId = account.userId();
        this.me = account.me();
        this.user = account.user();
        this.displayName = account.displayName();
        this.email = account.email();
        this.tokens = account.tokens();
        this.authEnabled = account.authEnabled();
        this.namespaces = namespaceChoice.all();
        this.defaultNamespace = namespaceChoice.defaultNamespace();
        this.defaultOpen = namespaceChoice.defaultOpen();
        this.active = namespaceChoice.active();
        this.connections = List.copyOf(toolSetup.connections());
        this.connectionStore = toolSetup.connectionStore();
        this.userTools = List.copyOf(toolSetup.userTools());
        this.toolCatalogue = Map.copyOf(toolSetup.catalogue());
        this.userToolStore = toolSetup.userToolStore();
    }

    public ProfilePage section(String tab) {
        this.section = tab == null || tab.isBlank() ? null : tab.strip();
        return this;
    }

    public ProfilePage memoryTab(UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    public ProfilePage timeZone(ZoneId effective) {
        this.timeZone = effective;
        return this;
    }

    public UiPage render() {
        UiDetail details = UiDetail.of("profile-user", title()).icon("user-round")
                .field(UiField.text("userId", "User id", userId.value()))
                .field(UiField.text("email", "E-mail", orDash(email != null ? email : user == null ? null : user.email())))
                .field(UiField.text("since", "Known since", user == null ? "—" : time(user.createdAt())));
        UiText help = UiText.of("profile-token-help",
                "A program calls the REST API (/api/…, /v1/…) as you with one of your tokens, sent as the "
                + "header \"Authorization: Bearer <token>\". A token's secret is shown once, when it is "
                + "created. Revoke a token you no longer need — programs using it stop working at once.");
        UiStack account = UiStack.of("profile-account").gap(20);
        if (!authEnabled) {
            account.child(authOffNote("profile-auth-off"));
        }
        account.child(details);
        if (timeZone != null) {
            account.child(timeZoneForm(user == null ? null : user.timeZone(), timeZone, null));
        }
        UiSection page = UiSection.of("profile", null)
                .section("profile-tab-account", "Account", account)
                .section("profile-tab-namespaces", "Namespaces",
                        namespaces(me, namespaces, defaultNamespace, defaultOpen, active))
                .section("profile-tab-my-tools", "My tools",
                        UserToolListComponent.render(userTools, toolCatalogue, userToolStore))
                .section("profile-tab-connections", "Connections",
                        ConnectionListComponent.render(connections, connectionStore))
                .section("profile-tab-variables", "Your variables",
                        UiStack.of("profile-variables").gap(20)
                                .child(environment(user == null ? Map.of() : user.environment())))
                .section("profile-tab-namespace-variables", "Namespace variables",
                        namespaceVariables(me, namespaces, defaultNamespace, defaultOpen))
                .section("profile-tab-tokens", "API tokens", UiStack.of("profile-tokens").gap(12)
                        .child(tokenTable(tokens))
                        .child(help));
        if (memoryTab != null) page.section("profile-tab-memory", "Memory", memoryTab);
        if (section != null) page.initialSection("profile-tab-" + section);
        return UiPage.of(AdminLayout.PROFILE_URL, page);
    }

    public static UiNode namespaceVariables(Actor me, List<NamespaceDefinition> namespaces, Namespace defaultNamespace,
                                            boolean defaultOpen) {
        UiStack stack = UiStack.of(NAMESPACE_ENVIRONMENT_ID).gap(16);
        stack.child(UiText.of(NAMESPACE_ENVIRONMENT_ID + "-note",
                "A ${VAR} in an LLM config takes your own variable first, then the variable of the "
                        + "namespace you work in, then the server's environment. The variables of a namespace "
                        + "are shared with everyone in it; its admins set them."));
        List<NamespaceDefinition> created = namespaces.stream()
                .filter(ns -> !(defaultOpen && ns.id().equals(defaultNamespace)) && ns.isAdmin(me))
                .toList();
        if (created.isEmpty()) {
            stack.child(UiText.of(NAMESPACE_ENVIRONMENT_ID + "-none",
                    "You are not an admin of any namespace, so there are no namespace variables for you to set. "
                            + "Create one from the namespace switcher in the header."));
            return stack;
        }
        for (NamespaceDefinition ns : created) {
            stack.child(EnvironmentVariableComponent.namespaceTable(ns));
        }
        return stack;
    }

    public static UiTable tokenTable(List<ApiToken> tokens) {
        UiTable table = UiTable.of(TOKENS_ID, "API tokens").stackOnMobile(true).icon("key-round")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("hint", "Token"))
                .column(UiTable.Column.text("created", "Created"))
                .column(UiTable.Column.text("lastUsed", "Last used"))
                .column(UiTable.Column.text("expires", "Expires"))
                .action(UiAction.primary("new-token", "New token").icon("add")
                        .onClick(ApiTokenRoutes.newToken()))
                .rowAction(UiAction.danger("revoke", "Revoke").icon("delete")
                        .confirm("Revoke this token? Programs using it stop working at once.")
                        .onClick(ApiTokenRoutes.revokeRow()));
        for (ApiToken token : tokens) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", token.id().value());
            row.put("name", orDash(token.name()));
            row.put("hint", token.hint() == null ? "—" : token.hint() + "…");
            row.put("created", time(token.createdAt()));
            row.put("lastUsed", token.lastUsedAt() == null ? "never" : time(token.lastUsedAt()));
            row.put("expires", token.expiresAt() == null ? "never" : time(token.expiresAt()));
            table.row(row);
        }
        return table;
    }

    public static UiNode namespaces(Actor me, List<NamespaceDefinition> namespaces, Namespace defaultNamespace,
                                    boolean defaultOpen, Namespace active) {
        boolean shapesOne = namespaces.stream()
                .anyMatch(ns -> ns.isAdmin(me) && !(ns.id().equals(defaultNamespace) && defaultOpen));
        UiTable table = UiTable.of(NAMESPACES_ID, "Namespaces").stackOnMobile(true).icon("layers")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("namespace", "Id"))
                .column(UiTable.Column.text("role", "Your role"))
                .column(UiTable.Column.text("members", "Members"))
                .column(UiTable.Column.text("created", "Created"))
                .rowAction(UiAction.secondary("switch", "Switch to").icon("arrow-right")
                        .onClick(NamespaceRoutes.switchToRow()))
                .rowAction(UiAction.secondary("leave", "Leave").icon("log-out")
                        .confirm("Leave this namespace? You will need a new invitation to come back.")
                        .onClick(ProfileNamespaceRoutes.leaveRow()))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this namespace with everything in it — agents, sessions, files, workflows, "
                                + "vector stores, MCP servers? This cannot be undone.")
                        .onClick(ProfileNamespaceRoutes.deleteRow()));
        if (shapesOne) {
            table.rowAction(UiAction.secondary("invite", "Invite…").icon("user-plus")
                    .onClick(ProfileNamespaceRoutes.inviteDialogRow()));
        }
        for (NamespaceDefinition ns : namespaces) {
            boolean isDefault = ns.id().equals(defaultNamespace) && defaultOpen;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", ns.id().value());
            row.put("name", ns.label() + (ns.id().equals(active) ? " (current)" : ""));
            row.put("namespace", ns.id().value());
            row.put("role", isDefault ? "everyone" : role(ns, me));
            row.put("members", isDefault ? "every signed-in user"
                    : String.valueOf(ns.admins().size() + ns.users().size()));
            row.put("created", time(ns.createdAt()));
            table.row(row);
        }
        return table;
    }

    private static String role(NamespaceDefinition ns, Actor me) {
        if (ns.isCreator(me)) return "creator";
        return ns.role(me).map(r -> r == NamespaceRole.ADMIN ? "admin" : "user").orElse("—");
    }

    public static UiNode environment(Map<String, String> environment) {
        return EnvironmentVariableComponent.table(ENVIRONMENT_ID, "Your variables", environment.keySet(),
                ProfileRoutes.newVariable(), ProfileRoutes.removeVariableRow(),
                "Remove this variable? A config that refers to it falls back to the namespace's or the server's value.");
    }

    public static UiForm timeZoneForm(String chosen, ZoneId effective, String error) {
        String current = effective.getId();
        List<UiField.Option> options = new java.util.ArrayList<>();
        java.util.SortedSet<String> ids = new java.util.TreeSet<>(REGION_ZONES);
        ids.add(current);
        for (String id : ids) options.add(UiField.Option.of(id, id));
        String hint = "Your agents read a time without an offset — \"tomorrow at 16:16\", 2026-09-25T16:16 — "
                + "in this zone, and show times in it. "
                + (chosen != null ? "In " + current + " it is " + java.time.ZonedDateTime.now(effective)
                        .format(DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)) + " now."
                : "You have not chosen one; the installation's zone applies.");
        UiForm form = UiForm.of(TIME_ZONE_FORM_ID, "Time zone")
                .field(UiField.select("timeZone", "Time zone", current, options).asEditable().hint(hint))
                .action(UiAction.primary(TIME_ZONE_FORM_ID + "-save", "Save").icon("save")
                        .onClick(ProfileRoutes.saveTimeZone(TIME_ZONE_FORM_ID)));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    private static final java.util.Set<String> REGION_ZONES = java.time.ZoneId.getAvailableZoneIds().stream()
            .filter(id -> id.equals("UTC") || (id.contains("/") && !id.startsWith("Etc/")
                    && !id.startsWith("SystemV/") && Character.isUpperCase(id.charAt(0))))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    public static UiForm inviteForm(NamespaceDefinition ns, String error) {
        String id = ns.id().value();
        return InviteFormComponent.of(INVITE_FORM_ID, null, error, ProfileNamespaceRoutes.invite(INVITE_FORM_ID, id))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ProfileNamespaceUiService.INVITE_DIALOG_ID)));
    }

    public static UiForm newTokenForm(String error) {
        UiForm form = UiForm.of(NEW_TOKEN_FORM_ID, null)
                .field(UiField.text("name", "Name", null).asEditable().asRequired()
                        .placeholder("e.g. laptop, CI")
                        .hint("What the token is for — it names the token in the list."))
                .field(UiField.select("expiresIn", "Expires", "90", List.of(
                                UiField.Option.of("30", "in 30 days"),
                                UiField.Option.of("90", "in 90 days"),
                                UiField.Option.of("365", "in a year"),
                                UiField.Option.of("never", "never")))
                        .asEditable())
                .action(UiAction.primary("create", "Create token").icon("key-round")
                        .onClick(ApiTokenRoutes.create(NEW_TOKEN_FORM_ID)))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ApiTokenUiService.CREATE_DIALOG_ID)));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    public static UiNode secretView(String secret, String baseUrl, boolean authEnabled) {
        UiForm form = UiForm.of("api-token-secret", null)
                .field(UiField.text("secret", "Your new token", secret).asEditable()
                        .trailing(UiAction.secondary("copy-secret", "Copy").icon("copy")
                                .onClick(UiTrigger.invoke("mc-copy-field")))
                        .hint("Copy it now. It is shown only this once and cannot be displayed again."))
                .content(UiText.of("api-token-example",
                        "curl -H \"Authorization: Bearer " + secret + "\" " + baseUrl + "/api/agents"));
        if (!authEnabled) {
            form.content(authOffNote("api-token-auth-off"));
        }
        return form.action(UiAction.primary("done", "Done")
                .onClick(DialogPatch.close(ApiTokenUiService.SECRET_DIALOG_ID)));
    }

    private static UiNode authOffNote(String id) {
        return UiText.of(id, "⚠ " + AUTH_OFF_NOTE).withCssClass("task-card-body");
    }

    private String title() {
        if (displayName != null && !displayName.isBlank()) return displayName;
        return user != null ? user.label() : userId.value();
    }

    private static String time(Instant instant) {
        return instant == null ? "—" : TIME.format(instant);
    }

    private static String orDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
