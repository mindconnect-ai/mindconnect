package ai.mindconnect.adminui.ui;

import ai.mindconnect.adminui.branding.BrandingProperties;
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
     */
    public AdminLayout(String userName, boolean authEnabled, String versionLabel) {
        this(userName, authEnabled, versionLabel, null, null, false);
    }

    /**
     * @param taskBadge  null when the host has no task monitor
     * @param taskStream the user's live feed, put on every page so the SPA
     *                   attaches once and keeps it across navigation
     */
    public AdminLayout(String userName, boolean authEnabled, String versionLabel,
                       UiNode taskBadge, UiPage.ActiveStream taskStream) {
        this(userName, authEnabled, versionLabel, taskBadge, taskStream, false);
    }

    /**
     * @param mcpGateway whether a gateway bean serves the MCP screen: a nav
     *                   item to a route nobody serves is a 404 with a label
     */
    public AdminLayout(String userName, boolean authEnabled, String versionLabel,
                       UiNode taskBadge, UiPage.ActiveStream taskStream, boolean mcpGateway) {
        this(userName, authEnabled, versionLabel, taskBadge, taskStream, mcpGateway, false);
    }

    /** @param registry whether this host can browse registries, for the same reason as {@code mcpGateway} */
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

        header.user(UiHeader.User.of(userName, initials(userName), "/admin/profile"));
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
        menu.item(navItem("nav-chat", "Chat", "/chat", "chat", navigate));
        if (chatOnly) {
            // The friendly half only: the server refuses the admin routes as well.
            contributed(menu, navigate);
            version(menu);
            return menu;
        }
        menu.item(aiGroup(navigate));
        menu.item(toolsGroup(navigate));
        menu.item(dataGroup(navigate));
        contributed(menu, navigate);
        menu.item(installGroup(navigate));
        menu.item(navItem("nav-api", "API", "/admin/api-explorer", "code", navigate));
        version(menu);
        return menu;
    }

    /** A contribution to a group the menu already has joins it instead of standing beside it. */
    private void contributed(UiMenu menu, String navigate) {
        java.util.Map<String, UiMenuItem> groups = new java.util.LinkedHashMap<>();
        for (UiMenuItem shipped : menu.getItems()) {
            if (shipped.getChildren() != null && !shipped.getChildren().isEmpty()) groups.put(shipped.getId(), shipped);
        }
        java.util.Set<String> touched = new java.util.HashSet<>();
        for (AdminMenuContribution.Entry entry : contributed) {
            if (!entry.isGroup()) {
                menu.item(navItem(entry.id(), entry.label(), entry.href(), entry.icon(), navigate));
                continue;
            }
            UiMenuItem group = groups.get(entry.id());
            if (group == null) {
                group = UiMenuItem.group(entry.id(), entry.label());
                if (entry.icon() != null) group.icon(entry.icon());
                groups.put(entry.id(), group);
                menu.item(group);
            }
            touched.add(entry.id());
            for (AdminMenuContribution.Entry child : entry.children()) {
                group.child(navItem(child.id(), child.label(), child.href(), child.icon(), navigate));
            }
        }
        for (String id : touched) {
            UiMenuItem group = groups.get(id);
            group.open(group.getChildren().stream().anyMatch(UiMenuItem::isSelected));
        }
    }

    /** Everybody sees it: which build is running is not an administrator's secret. */
    private void version(UiMenu menu) {
        if (versionLabel != null) {
            menu.item(UiMenuItem.of("nav-version", versionLabel).icon("info")
                    .onClick(UiTrigger.api("GET", "/admin/api/about")));
        }
    }

    private UiMenuItem aiGroup(String navigate) {
        UiMenuItem ai = UiMenuItem.group("nav-group-ai", "AI").icon("bot");
        ai.child(navItem("nav-agents", "Agents", "/admin/agents", "bot", navigate));
        ai.child(navItem("nav-llm-configs", "LLM Configs", "/admin/llm-configs", "ai", navigate));
        ai.child(navItem("nav-skills", "Skills", "/admin/skills", "graduation-cap", navigate));
        return openWhenSelected(ai);
    }

    private UiMenuItem toolsGroup(String navigate) {
        UiMenuItem toolGroup = UiMenuItem.group("nav-group-tools", "Tools").icon("tools");
        toolGroup.child(navItem("nav-tools", "Tools", "/admin/tools", "tools", navigate));
        if (mcpGateway) {
            toolGroup.child(navItem("nav-mcp", "MCP Servers", "/mcp-gateway", "plug", navigate));
        }
        toolGroup.child(navItem("nav-workflows", "Workflows", "/workflow-admin", "branch", navigate));
        return openWhenSelected(toolGroup);
    }

    private UiMenuItem dataGroup(String navigate) {
        UiMenuItem data = UiMenuItem.group("nav-group-data", "Data").icon("database");
        data.child(navItem("nav-vector-stores", "Vector Stores", "/admin/vector-stores", "database", navigate));
        data.child(navItem("nav-memories", "Memory", "/admin/memories", "brain", navigate));
        return openWhenSelected(data);
    }

    /** A group is open while one of its links is the current page, so the selected item is never hidden. */
    private static UiMenuItem openWhenSelected(UiMenuItem group) {
        return group.open(group.getChildren().stream().anyMatch(UiMenuItem::isSelected));
    }

    private UiMenuItem installGroup(String navigate) {
        UiMenuItem install = UiMenuItem.group("nav-install", "Install").icon("download");
        if (registry) {
            install.child(navItem("nav-registry", "Registry", "/registry", "package", navigate));
        }
        install.child(navItem("nav-migrations", "Migrations", "/admin/migrations", "refresh", navigate));
        install.child(navItem("nav-extensions", "Extensions", "/admin/extensions", "package", navigate));
        return openWhenSelected(install);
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
