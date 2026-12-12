package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiHeader;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the shared admin-ui chrome (header, side navigation, content) as a
 * semantic-ui {@link UiAppShell}, so no layout CSS lives on our side. Created
 * per request, so the shell reflects who is signed in.
 */
public final class AdminLayout {

    /** The page of the signed-in user, linked from the header. */
    public static final String PROFILE_URL = "/admin/profile";

    private final String userName;
    private final boolean authEnabled;
    private final String versionLabel;
    private final UiNode taskBadge;
    /** The notification bell, or null on a host that keeps no notifications. */
    private UiNode notificationBell;
    private final UiPage.ActiveStream taskStream;
    /** Whether this host has an MCP gateway to administer; false hides its entry. */
    private final boolean mcpGateway;
    /** Whether this host can browse registries; false hides its entry. */
    private final boolean registry;

    /**
     * Whether the navigation is the chat alone, for a plain user of the
     * namespace. Set per render: it follows the namespace, not the account.
     */
    private boolean chatOnly;
    /** Null when the host has no namespaces. */
    private NamespaceSwitch namespaceSwitch;
    private Brand brand = Brand.DEFAULT;
    /** Already filtered for this viewer. */
    private List<AdminMenuContribution.Entry> contributed = List.of();

    /**
     * The installation's name and mark in the header.
     *
     * @param logo null for none
     * @param href where a click on heading or logo leads
     */
    public record Brand(String title, String logo, String href) {
        /** The shipped brand. */
        public static final Brand DEFAULT = new Brand(BrandingProperties.DEFAULT_TITLE,
                BrandingProperties.DEFAULT_LOGO, BrandingProperties.DEFAULT_LOGO_HREF);
    }

    /** The switcher's content: the active namespace and every one the user may switch to. */
    public record NamespaceSwitch(String activeId, String activeLabel, List<Entry> entries) {
        public record Entry(String id, String label) {}
    }

    /**
     * @param authEnabled  the logout link is shown only then; with auth off the user is a fixed dev user
     * @param versionLabel null when this is not a packaged build
     * @param taskBadge    null when the host has no task monitor
     * @param taskStream   the user's live feed, put on every page so the SPA
     *                     attaches once and keeps it across navigation
     * @param mcpGateway   whether a gateway bean serves the MCP screen: a nav
     *                     item to a route nobody serves is a 404 with a label
     * @param registry     whether this host can browse registries, for the same reason
     */
    public AdminLayout(String userName, boolean authEnabled, String versionLabel,
                       UiNode taskBadge, UiPage.ActiveStream taskStream, boolean mcpGateway,
                       boolean registry) {
        this.userName = userName;
        this.authEnabled = authEnabled;
        this.versionLabel = versionLabel;
        this.taskBadge = taskBadge;
        this.taskStream = taskStream;
        this.mcpGateway = mcpGateway;
        this.registry = registry;
    }

    public AdminLayout brand(Brand brand) {
        this.brand = brand == null ? Brand.DEFAULT : brand;
        return this;
    }

    /** Only where the host keeps notifications: a bell that can never ring is clutter. */
    public AdminLayout notifications(UiNode bell) {
        this.notificationBell = bell;
        return this;
    }

    /** Adds the namespace switcher to the header; without it the shell shows no namespace at all. */
    public AdminLayout namespaces(NamespaceSwitch namespaceSwitch) {
        this.namespaceSwitch = namespaceSwitch;
        return this;
    }

    /**
     * Only the node is wrapped: every other page-level field must survive
     * untouched, or features like the live-run stream resume silently break.
     */
    public UiPage withLayout(UiPage page) {
        UiAppShell shell = UiAppShell.of("admin-layout")
                .header(buildHeader())
                .menu(buildMenu(page.getNavigate()))
                .content(page.getNode());

        UiPage out = UiPage.of(page.getNavigate(), shell);
        out.setToasts(page.getToasts());
        out.setDialogs(page.getDialogs());
        out.setActiveStreams(withTaskStream(page.getActiveStreams()));
        return out;
    }

    /**
     * The client opens a stream only when it has none under that channel id,
     * so naming the task feed on every page costs nothing after the first.
     */
    private List<UiPage.ActiveStream> withTaskStream(List<UiPage.ActiveStream> streams) {
        if (taskStream == null) return streams;
        List<UiPage.ActiveStream> out = streams == null ? new ArrayList<>() : new ArrayList<>(streams);
        boolean present = out.stream().anyMatch(s -> taskStream.getChannelId().equals(s.getChannelId()));
        if (!present) out.add(taskStream);
        return out;
    }

    private UiHeader buildHeader() {
        var header = UiHeader.of(brand.title()).brandHref(brand.href())
                // Extras that do not fit go into a "⋯" menu rather than squeezing the brand on a phone.
                .extrasOverflow(UiHeader.ExtrasOverflow.MENU);
        // No logo is a valid answer: the heading alone, not the shipped logo as a fallback.
        if (brand.logo() != null) {
            header.brandLogo(brand.logo());
        }

        if (taskStream != null) {
            // The SPA keeps the user's stream attached across navigation by this
            // element: its id is the channel id, on every page, badge or no badge.
            UiStack live = UiStack.of(taskStream.getChannelId())
                    .direction(UiStack.Direction.HORIZONTAL).gap(0);
            live.withCssClass("user-stream-anchor");
            if (taskBadge != null) live.child(taskBadge);
            header.extra(live);
        } else if (taskBadge != null) {
            header.extra(taskBadge);
        }
        // Order: server (tasks) → you (bell) → where you are (namespace).
        if (notificationBell != null) {
            header.extra(notificationBell);
        }
        if (namespaceSwitch != null) {
            UiMenuButton switcher = UiMenuButton.of("namespace-switch")
                    .label(namespaceSwitch.activeLabel()).icon("layers")
                    .variant(UiMenuButton.Variant.BUTTON).align(UiMenuButton.Align.END);
            for (NamespaceSwitch.Entry entry : namespaceSwitch.entries()) {
                boolean active = entry.id().equals(namespaceSwitch.activeId());
                switcher.item(UiMenuItem.of("namespace-switch-" + entry.id(), entry.label())
                        .icon(active ? "check" : "layers").selected(active)
                        .onClick(UiTrigger.api("POST", "/admin/api/namespaces/switch/" + entry.id())));
            }
            switcher.item(UiMenuItem.divider());
            switcher.item(UiMenuItem.of("namespace-new", "New namespace…").icon("add")
                    .onClick(UiTrigger.api("GET", "/admin/api/namespaces/new")));
            switcher.item(UiMenuItem.link("namespace-manage", "Namespaces & members", "/admin/namespaces").icon("users"));
            header.extra(switcher);
        }
        // A plain link: logout leaves the SPA. With auth off the dev user has nothing to log out of.
        if (authEnabled) {
            header.extra(UiLink.of("logout", "/admin/logout", "Logout"));
        }

        header.user(UiHeader.User.of(userName, initials(userName), PROFILE_URL));
        return header;
    }

    /** Renders the chat alone — for a user of this namespace, who shapes nothing in it. */
    public AdminLayout chatOnly(boolean chatOnly) {
        this.chatOnly = chatOnly;
        return this;
    }

    /** The entries modules add to the sidebar, in order and already filtered for this viewer. */
    public AdminLayout contributions(List<AdminMenuContribution.Entry> entries) {
        this.contributed = entries == null ? List.of() : List.copyOf(entries);
        return this;
    }

    private UiMenu buildMenu(String navigate) {
        UiMenu menu = UiMenu.of("app-menu", null);
        menu.mode(UiMenu.Mode.RESPONSIVE);
        List<AdminMenuContribution.Entry> head = new ArrayList<>();
        List<AdminMenuContribution.Entry> tail = new ArrayList<>();
        head.add(AdminMenuContribution.Entry.of("nav-chat", "Chat", "/chat", "chat"));
        if (!chatOnly) {
            // A plain user gets the friendly half only: the server refuses the admin routes as well.
            head.addAll(List.of(aiGroup(), toolsGroup(), dataGroup()));
            tail.add(installGroup());
            tail.add(AdminMenuContribution.Entry.of("nav-api", "API", "/admin/api-explorer", "code"));
        }
        List<AdminMenuContribution.Entry> all = new ArrayList<>(head);
        all.addAll(tail);
        all.addAll(contributed);
        // Contributions stand after the shipped sections and before the tail, unless they join a shipped group.
        java.util.Set<String> tailIds = new java.util.HashSet<>(tail.stream().map(AdminMenuContribution.Entry::id).toList());
        List<AdminMenuContribution.Entry> merged = distinct(all);
        merged.stream().filter(entry -> !tailIds.contains(entry.id())).forEach(entry -> menu.item(item(entry, navigate)));
        merged.stream().filter(entry -> tailIds.contains(entry.id())).forEach(entry -> menu.item(item(entry, navigate)));
        version(menu);
        return menu;
    }

    /**
     * Every id once, the first occurrence winning. A group keeps its first occurrence's label and the
     * first icon any occurrence names; later occurrences only add members.
     */
    public static List<AdminMenuContribution.Entry> distinct(List<AdminMenuContribution.Entry> entries) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Map<String, List<AdminMenuContribution.Entry>> groupMembers = new java.util.LinkedHashMap<>();
        java.util.Map<String, AdminMenuContribution.Entry> groups = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> groupIcons = new java.util.HashMap<>();
        List<Object> order = new ArrayList<>();   // links, and group ids, in first-seen order
        for (AdminMenuContribution.Entry entry : entries) {
            if (!entry.isGroup()) {
                if (seen.add(entry.id())) order.add(entry);
                continue;
            }
            if (!groups.containsKey(entry.id())) {
                groups.put(entry.id(), entry);
                order.add(entry.id());
            }
            if (entry.icon() != null) groupIcons.putIfAbsent(entry.id(), entry.icon());
            List<AdminMenuContribution.Entry> members = groupMembers.computeIfAbsent(entry.id(), id -> new ArrayList<>());
            for (AdminMenuContribution.Entry child : entry.children()) {
                if (seen.add(child.id())) members.add(child);
            }
        }
        List<AdminMenuContribution.Entry> kept = new ArrayList<>();
        for (Object item : order) {
            if (item instanceof AdminMenuContribution.Entry link) {
                kept.add(link);
            } else {
                AdminMenuContribution.Entry group = groups.get((String) item);
                List<AdminMenuContribution.Entry> members = groupMembers.get(group.id());
                if (!members.isEmpty()) {
                    kept.add(new AdminMenuContribution.Entry(group.id(), group.label(), null,
                            groupIcons.get(group.id()), members));
                }
            }
        }
        return kept;
    }

    /** A group is open while one of its links is the current page, so the selected item is never hidden. */
    private static UiMenuItem item(AdminMenuContribution.Entry entry, String navigate) {
        if (!entry.isGroup()) return navItem(entry.id(), entry.label(), entry.href(), entry.icon(), navigate);
        UiMenuItem group = UiMenuItem.group(entry.id(), entry.label());
        if (entry.icon() != null) group.icon(entry.icon());
        for (AdminMenuContribution.Entry child : entry.children()) {
            group.child(navItem(child.id(), child.label(), child.href(), child.icon(), navigate));
        }
        return group.open(group.getChildren().stream().anyMatch(UiMenuItem::isSelected));
    }

    /** Everybody sees it: which build is running is not an administrator's secret. */
    private void version(UiMenu menu) {
        if (versionLabel != null) {
            menu.item(UiMenuItem.of("nav-version", versionLabel).icon("info")
                    .onClick(UiTrigger.api("GET", "/admin/api/about")));
        }
    }

    private static AdminMenuContribution.Entry aiGroup() {
        return AdminMenuContribution.Entry.group("nav-group-ai", "AI", "bot", List.of(
                AdminMenuContribution.Entry.of("nav-agents", "Agents", "/admin/agents", "bot"),
                AdminMenuContribution.Entry.of("nav-llm-configs", "LLM Configs", "/admin/llm-configs", "ai"),
                AdminMenuContribution.Entry.of("nav-skills", "Skills", "/admin/skills", "graduation-cap")));
    }

    private AdminMenuContribution.Entry toolsGroup() {
        List<AdminMenuContribution.Entry> tools = new ArrayList<>();
        tools.add(AdminMenuContribution.Entry.of("nav-tools", "Tools", "/admin/tools", "tools"));
        if (mcpGateway) {
            tools.add(AdminMenuContribution.Entry.of("nav-mcp", "MCP Servers", "/mcp-gateway", "plug"));
        }
        tools.add(AdminMenuContribution.Entry.of("nav-workflows", "Workflows", "/workflow-admin", "branch"));
        return AdminMenuContribution.Entry.group("nav-group-tools", "Tools", "tools", tools);
    }

    private static AdminMenuContribution.Entry dataGroup() {
        return AdminMenuContribution.Entry.group("nav-group-data", "Data", "database", List.of(
                AdminMenuContribution.Entry.of("nav-vector-stores", "Vector Stores", "/admin/vector-stores", "database"),
                AdminMenuContribution.Entry.of("nav-memories", "Memory", "/admin/memories", "brain")));
    }

    private AdminMenuContribution.Entry installGroup() {
        List<AdminMenuContribution.Entry> install = new ArrayList<>();
        if (registry) {
            install.add(AdminMenuContribution.Entry.of("nav-registry", "Registry", "/registry", "package"));
        }
        install.add(AdminMenuContribution.Entry.of("nav-migrations", "Migrations", "/admin/migrations", "refresh"));
        install.add(AdminMenuContribution.Entry.of("nav-extensions", "Extensions", "/admin/extensions", "package"));
        return AdminMenuContribution.Entry.group("nav-install", "Install", "download", install);
    }

    /** Selected while the page's {@code navigate} path falls under the entry's section (a prefix match). */
    private static UiMenuItem navItem(String id, String label, String href, String icon, String navigate) {
        return UiMenuItem.link(id, label, href).icon(icon).selected(isActive(href, navigate));
    }

    private static boolean isActive(String href, String navigate) {
        if (navigate == null) return false;
        // Sessions are opened from an agent, so they belong to the Agents section.
        if (href.equals("/admin/agents") && navigate.startsWith("/admin/sessions")) {
            return true;
        }
        return navigate.startsWith(href);
    }

    private static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        String[] parts = name.trim().split("[\\s_.-]+");
        if (parts.length >= 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
        }
        return name.substring(0, Math.min(2, name.length())).toUpperCase();
    }
}
