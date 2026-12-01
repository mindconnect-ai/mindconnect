package ai.mindconnect.adminui.ui.page;

import ai.mindconnect.adminui.ui.AdminLayout;
import ai.mindconnect.adminui.ui.AdminPage;
import ai.mindconnect.adminui.ui.component.ConnectionsComponent;
import ai.mindconnect.adminui.ui.component.UserToolsComponent;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolVariable;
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
public class ProfilePage extends AdminPage {

    /** The token table — replaced in place after a token is created or revoked. */
    public static final String TOKENS_ID = "api-tokens";
    /** The namespaces table — replaced in place after an invitation. */
    public static final String NAMESPACES_ID = "profile-namespaces";
    static final String INVITE_FORM_ID = "namespace-invite-form";
    /** The variables table — replaced in place after a variable is added or removed. */
    public static final String ENVIRONMENT_ID = "profile-environment";
    static final String ENVIRONMENT_FORM_ID = "profile-environment-form";
    /** The table of what the installed tools ask for — replaced beside the user's own after every change. */
    public static final String TOOL_VARIABLES_ID = "profile-tool-variables";
    /** The namespace variables tab's content — replaced when a namespace the user administers comes or goes. */
    public static final String NAMESPACE_ENVIRONMENT_ID = "profile-namespace-variables";
    /** The time zone form — replaced in place after it is saved. */
    public static final String TIME_ZONE_FORM_ID = "profile-time-zone";

    /** What a user of an installation without authentication has to know before trusting a token to protect anything. */
    public static final String AUTH_OFF_NOTE = "Authentication is off on this installation: the API answers every "
            + "request as the dev user, with or without a token. A token only protects anything where "
            + "authentication is on (mindconnect.auth.enabled).";

    static final String API = "/admin/api/profile";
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
    private final List<ToolVariableRow> toolVariables;
    private final List<ConnectionsComponent.Card> connections;
    private final boolean connectionStore;
    private final List<UserToolsComponent.Row> userTools;
    private final Map<String, java.util.Set<String>> toolCatalogue;
    private final boolean userToolStore;
    /** Null leaves the time zone form out. */
    private ZoneId timeZone;
    /** Null leaves the tab out. */
    private UiNode memoryTab;

    /**
     * Who is signed in, as the Account tab shows it.
     *
     * @param me          who the signed-in user is to a namespace — id and the address they are
     *                    listed under, which the namespace service answers
     * @param user        the stored user record; null before it was first recorded
     * @param displayName the name the login carries; null to fall back to the record
     * @param email       the e-mail the login carries; null to fall back to the record
     * @param authEnabled whether this installation checks tokens at all
     */
    public record Account(UserId userId, Actor me, User user, String displayName, String email,
                          List<ApiToken> tokens, boolean authEnabled) { }

    /**
     * Where the user may work.
     *
     * @param all         the default namespace first
     * @param defaultOpen whether the default namespace still takes every signed-in user
     */
    public record NamespaceChoice(List<NamespaceDefinition> all, Namespace defaultNamespace, boolean defaultOpen,
                                  Namespace active) { }

    /**
     * What the installed tools ask of this user and what the user keeps for them. Empty lists
     * and {@code false} on a host that has no tools, keeps no connections or no per-user tools.
     *
     * @param connectionStore false on a host that keeps no connections; the tab says so
     * @param userToolStore   false on a host that keeps no per-user tools; the tab says so
     */
    public record ToolSetup(List<ToolVariableRow> variables, List<ConnectionsComponent.Card> connections,
                            boolean connectionStore, List<UserToolsComponent.Row> userTools,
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
        this.toolVariables = List.copyOf(toolSetup.variables());
        this.connections = List.copyOf(toolSetup.connections());
        this.connectionStore = toolSetup.connectionStore();
        this.userTools = List.copyOf(toolSetup.userTools());
        this.toolCatalogue = Map.copyOf(toolSetup.catalogue());
        this.userToolStore = toolSetup.userToolStore();
    }

    /** What agents remember about the user; {@code null} leaves the tab out. */
    public ProfilePage memoryTab(UiNode memory) {
        this.memoryTab = memory;
        return this;
    }

    /**
     * With the time zone form in the Account tab.
     *
     * @param effective the zone the user's agents work in now: theirs, else the installation's
     */
    public ProfilePage timeZone(ZoneId effective) {
        this.timeZone = effective;
        return this;
    }

    @Override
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
        // Tab ids differ from the table ids inside: a tab id becomes its panel's
        // DOM id, and tables are replaced in place by id.
        UiSection page = UiSection.of("profile", null)
                .section("profile-tab-account", "Account", account)
                .section("profile-tab-namespaces", "Namespaces",
                        namespaces(me, namespaces, defaultNamespace, defaultOpen, active))
                .section("profile-tab-my-tools", "My tools",
                        UserToolsComponent.render(userTools, toolCatalogue, userToolStore))
                .section("profile-tab-connections", "Connections",
                        ConnectionsComponent.render(connections, connectionStore))
                .section("profile-tab-variables", "Your variables",
                        UiStack.of("profile-variables").gap(20)
                                .child(environment(user == null ? Map.of() : user.environment()))
                                .child(toolVariables(toolVariables)))
                .section("profile-tab-namespace-variables", "Namespace variables",
                        namespaceVariables(me, namespaces, defaultOpen ? defaultNamespace : null))
                .section("profile-tab-tokens", "API tokens", UiStack.of("profile-tokens").gap(12)
                        .child(tokenTable(tokens))
                        .child(help));
        if (memoryTab != null) page.section("profile-tab-memory", "Memory", memoryTab);
        return UiPage.of(AdminLayout.PROFILE_URL, page);
    }

    /**
     * The variables of every namespace the user administers, one table each; the open
     * default namespace has none of its own. The tables are the namespaces screen's, so
     * changes go through the same endpoints and land on the same ids.
     */
    public static UiNode namespaceVariables(Actor me, List<NamespaceDefinition> namespaces, Namespace defaultNamespace) {
        UiStack stack = UiStack.of(NAMESPACE_ENVIRONMENT_ID).gap(16);
        stack.child(UiText.of(NAMESPACE_ENVIRONMENT_ID + "-note",
                "A ${VAR} in an LLM config takes your own variable first, then the variable of the "
                        + "namespace you work in, then the server's environment. The variables of a namespace "
                        + "are shared with everyone in it; its admins set them."));
        List<NamespaceDefinition> created = namespaces.stream()
                .filter(ns -> !ns.id().equals(defaultNamespace) && ns.isAdmin(me))
                .toList();
        if (created.isEmpty()) {
            stack.child(UiText.of(NAMESPACE_ENVIRONMENT_ID + "-none",
                    "You are not an admin of any namespace, so there are no namespace variables for you to set. "
                            + "Create one from the namespace switcher in the header."));
            return stack;
        }
        for (NamespaceDefinition ns : created) {
            stack.child(NamespacesPage.environment(ns));
        }
        return stack;
    }

    /** The user's tokens, newest first as given, with a revoke action per row. */
    public static UiTable tokenTable(List<ApiToken> tokens) {
        UiTable table = UiTable.of(TOKENS_ID, "API tokens").stackOnMobile(true).icon("key-round")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("hint", "Token"))
                .column(UiTable.Column.text("created", "Created"))
                .column(UiTable.Column.text("lastUsed", "Last used"))
                .column(UiTable.Column.text("expires", "Expires"))
                .action(UiAction.primary("new-token", "New token").icon("add")
                        .dispatch("GET", API + "/tokens/new"))
                .rowAction(UiAction.danger("revoke", "Revoke").icon("delete")
                        .confirm("Revoke this token? Programs using it stop working at once.")
                        .dispatch("DELETE", API + "/tokens/{id}"));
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
                                    Namespace active) {
        return namespaces(me, namespaces, defaultNamespace, true, active);
    }

    /**
     * The user's namespaces with switch, leave and delete on every row; the controller
     * answers each with the deed or the reason. Invite is offered only to an admin of
     * one of them: a row action is on every row or on none.
     */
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
                        .dispatch("POST", NamespacesPage.API + "/switch/{id}"))
                .rowAction(UiAction.secondary("leave", "Leave").icon("log-out")
                        .confirm("Leave this namespace? You will need a new invitation to come back.")
                        .dispatch("POST", API + "/namespaces/{id}/leave"))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this namespace with everything in it — agents, sessions, files, workflows, "
                                + "vector stores, MCP servers? This cannot be undone.")
                        .dispatch("DELETE", API + "/namespaces/{id}"));
        if (shapesOne) {
            table.rowAction(UiAction.secondary("invite", "Invite…").icon("user-plus")
                    .dispatch("GET", API + "/namespaces/{id}/invite"));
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

    /** What the signed-in user is in {@code ns}: its creator, an admin they promoted, or a user. */
    private static String role(NamespaceDefinition ns, Actor me) {
        if (ns.isCreator(me)) return "creator";
        return ns.role(me).map(r -> r == NamespaceRole.ADMIN ? "admin" : "user").orElse("—");
    }

    /**
     * What {@code ${VAR}} placeholders in LLM configs resolve to for this user, before the
     * namespace's and the server's values. Names only: a value is never shown again.
     */
    public static UiNode environment(Map<String, String> environment) {
        return NamespacesPage.environmentTable(ENVIRONMENT_ID, "Your variables", environment.keySet(),
                API + "/environment",
                "Remove this variable? A config that refers to it falls back to the namespace's or the server's value.");
    }

    /**
     * One declared variable as this user stands to it.
     *
     * @param setByUser     true when the user has a variable of that name of their own
     * @param fromElsewhere true when the namespace or the server answers it: "not yours
     *                      to set" rather than "not set"
     */
    public record ToolVariableRow(ToolVariable variable, boolean setByUser, boolean fromElsewhere) {

        /** Set by the user, or by somebody on their behalf. */
        public boolean satisfied() {
            return setByUser || fromElsewhere;
        }
    }

    /** What the installed tools need from this user: knowledge nobody has alone. */
    public static UiNode toolVariables(List<ToolVariableRow> rows) {
        UiStack stack = UiStack.of(TOOL_VARIABLES_ID).gap(12);
        if (rows.isEmpty()) {
            stack.child(UiText.of(TOOL_VARIABLES_ID + "-none",
                    "No installed tool asks for a variable of yours."));
            return stack;
        }
        stack.child(UiText.of(TOOL_VARIABLES_ID + "-note",
                "The tools this installation offers look up these variables when they run for you. "
                        + "A missing one is only missing for you — the tool itself is installed and "
                        + "works for everyone who has filled it in."));
        UiTable table = UiTable.of(TOOL_VARIABLES_ID + "-table", "What the tools need").stackOnMobile(true)
                .icon("settings")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("what", "What it is"))
                .column(UiTable.Column.text("tool", "Used by"))
                .column(UiTable.Column.text("status", "Status"))
                .rowAction(UiAction.secondary("set", "Set").icon("edit")
                        .dispatch("GET", API + "/environment/new/{id}"));
        for (ToolVariableRow row : rows) {
            ToolVariable variable = row.variable();
            Map<String, Object> cells = new LinkedHashMap<>();
            cells.put("id", variable.name());
            cells.put("name", variable.name());
            cells.put("what", variable.title());
            cells.put("tool", orDash(variable.declaredBy()));
            cells.put("status", status(row));
            table.row(cells);
        }
        stack.child(table);
        return stack;
    }

    private static String status(ToolVariableRow row) {
        if (row.setByUser()) return "set by you";
        if (row.fromElsewhere()) return "from the namespace or the server";
        return row.variable().required() ? "required — not set" : "optional — not set";
    }

    /**
     * The add-a-variable form with a declared variable already named. The name
     * stays editable: a form that cannot be corrected is worse than one that can be got wrong.
     */
    public static UiForm environmentForm(ToolVariable variable, String error) {
        UiForm form = UiForm.of(ENVIRONMENT_FORM_ID, null)
                .field(UiField.text("name", "Name", variable.name()).asEditable().asRequired()
                        .hint("As a tool refers to it: ${" + variable.name() + "}."))
                .field(value(variable))
                .action(UiAction.primary(ENVIRONMENT_FORM_ID + "-save", "Save").icon("key-round")
                        .dispatch("POST", API + "/environment", ENVIRONMENT_FORM_ID))
                .action(UiAction.secondary(ENVIRONMENT_FORM_ID + "-cancel", "Cancel")
                        .dispatch("POST", API + "/environment/dialog/close"));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    /** A secret is masked and never shown again; a host or a port is plain text, because a typo has to be visible. */
    private static UiField value(ToolVariable variable) {
        String hint = variable.description() != null && !variable.description().isBlank()
                ? variable.description()
                : "The value the " + orDash(variable.declaredBy()) + " tools use for " + variable.title() + ".";
        UiField field = variable.secret()
                ? UiField.password("value", variable.title(), null)
                : UiField.text("value", variable.title(), variable.defaultValue());
        return field.asEditable().asRequired()
                .hint(variable.secret() ? hint + " Stored encrypted and never shown again." : hint);
    }

    /** The body of the "Add variable" dialog; {@code error} keeps it open with the reason. */
    public static UiForm environmentForm(String error) {
        return NamespacesPage.environmentForm(ENVIRONMENT_FORM_ID, error, API + "/environment",
                API + "/environment/dialog/close");
    }

    /**
     * The zone that gives a time without an offset its meaning for the user's
     * agents. The current zone is offered even when it is no region id.
     *
     * @param chosen    what the user record holds — chosen here or taken from the browser; null when neither
     * @param effective the zone in force, the installation's when {@code chosen} is null
     * @param error     why the last save was refused; null otherwise
     */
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
                        .dispatch("POST", API + "/time-zone", TIME_ZONE_FORM_ID));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    /** The zone ids a person picks from: Europe/Zurich, America/New_York, … and UTC — not the Etc/ and SystemV/ aliases. */
    private static final java.util.Set<String> REGION_ZONES = java.time.ZoneId.getAvailableZoneIds().stream()
            .filter(id -> id.equals("UTC") || (id.contains("/") && !id.startsWith("Etc/")
                    && !id.startsWith("SystemV/") && Character.isUpperCase(id.charAt(0))))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** The body of the invite dialog for {@code ns}; {@code error} keeps it open with the reason. */
    public static UiForm inviteForm(NamespaceDefinition ns, String error) {
        String id = ns.id().value();
        return NamespacesPage.inviteForm(INVITE_FORM_ID, null, id, error, API + "/namespaces/" + id + "/members")
                .action(UiAction.secondary("cancel", "Cancel")
                        .dispatch("POST", API + "/namespaces/dialog/close"));
    }

    /** The form of the "New token" dialog; {@code error} is shown above the fields when set. */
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
                        .dispatch("POST", API + "/tokens", NEW_TOKEN_FORM_ID))
                .action(UiAction.secondary("cancel", "Cancel")
                        .dispatch("POST", API + "/tokens/dialog/close"));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    /** The one view of a new token's secret, with a request that uses it. */
    public static UiNode secretView(String secret, String baseUrl, boolean authEnabled) {
        // An input, so the value can be selected by hand; semantic-ui has no clipboard
        // behaviour, so Copy uses the browser-side "mc-copy-field" handler.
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
                .dispatch("POST", API + "/tokens/dialog/close"));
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
