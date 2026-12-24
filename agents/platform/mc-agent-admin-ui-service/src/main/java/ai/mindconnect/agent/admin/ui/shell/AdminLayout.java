package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.admin.ui.extension.ExtensionListPage;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateListPage;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolListPage;
import ai.mindconnect.agent.admin.ui.skill.SkillListPage;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigListPage;
import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceListPage;
import ai.mindconnect.agent.admin.ui.route.AboutRoutes;
import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiHeader;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Admin shell: builds the header, side navigation and content of every admin page as a semantic-ui
 * app shell, per request.
 */
public final class AdminLayout {

    private static final String CHAT_ID = "nav-chat";

    public static final String PROFILE_URL = "/admin/profile";

    private final String userName;
    private final boolean authEnabled;
    private final String versionLabel;
    private final UiNode taskBadge;
    private UiNode notificationBell;
    private final UiPage.ActiveStream taskStream;
    private final boolean mcpGateway;
    private final boolean registry;

    private boolean chatOnly;
    private NamespaceSwitch namespaceSwitch;
    private Brand brand = Brand.DEFAULT;
    private List<AdminMenuContribution.Entry> contributed = List.of();
    private ChatNavigation chatNavigation = ChatNavigation.NONE;
    private UiSession uiSession = UiSession.inMemory();

    public record Brand(String title, String logo, String href) {
        public static final Brand DEFAULT = new Brand(BrandingProperties.DEFAULT_TITLE,
                BrandingProperties.DEFAULT_LOGO, BrandingProperties.DEFAULT_LOGO_HREF);
    }

    public record NamespaceSwitch(String activeId, String activeLabel, List<Entry> entries) {
        public record Entry(String id, String label) {}
    }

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

    public AdminLayout notifications(UiNode bell) {
        this.notificationBell = bell;
        return this;
    }

    public AdminLayout namespaces(NamespaceSwitch namespaceSwitch) {
        this.namespaceSwitch = namespaceSwitch;
        return this;
    }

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

    private List<UiPage.ActiveStream> withTaskStream(List<UiPage.ActiveStream> streams) {
        if (taskStream == null) return streams;
        List<UiPage.ActiveStream> out = streams == null ? new ArrayList<>() : new ArrayList<>(streams);
        boolean present = out.stream().anyMatch(s -> taskStream.getChannelId().equals(s.getChannelId()));
        if (!present) out.add(taskStream);
        return out;
    }

    private UiHeader buildHeader() {
        var header = UiHeader.of(brand.title()).brandHref(brand.href())
                .extrasOverflow(UiHeader.ExtrasOverflow.MENU);
        if (brand.logo() != null) {
            header.brandLogo(brand.logo());
        }

        headerItems().forEach(header::extra);
        if (authEnabled) {
            header.extra(UiLink.of("logout", "/admin/logout", "Logout"));
        }

        header.user(UiHeader.User.of(userName, initials(userName), PROFILE_URL));
        return header;
    }

    /**
     * What the header shows beside the brand and the user: live tasks, the notification bell, the namespace switch.
     * A host that frames the screens in a layout of its own shows these in its header.
     */
    public List<UiNode> headerItems() {
        List<UiNode> items = new ArrayList<>();
        if (taskStream != null) {
            UiStack live = UiStack.of(taskStream.getChannelId())
                    .direction(UiStack.Direction.HORIZONTAL).gap(0);
            live.withCssClass("user-stream-anchor");
            if (taskBadge != null) live.child(taskBadge);
            items.add(live);
        } else if (taskBadge != null) {
            items.add(taskBadge);
        }
        if (notificationBell != null) {
            items.add(notificationBell);
        }
        if (namespaceSwitch != null) {
            UiMenuButton switcher = UiMenuButton.of("namespace-switch")
                    .label(namespaceSwitch.activeLabel()).icon("layers")
                    .variant(UiMenuButton.Variant.BUTTON).align(UiMenuButton.Align.END);
            for (NamespaceSwitch.Entry entry : namespaceSwitch.entries()) {
                boolean active = entry.id().equals(namespaceSwitch.activeId());
                switcher.item(UiMenuItem.of("namespace-switch-" + entry.id(), entry.label())
                        .icon(active ? "check" : "layers").selected(active)
                        .onClick(NamespaceRoutes.switchTo(entry.id())));
            }
            switcher.item(UiMenuItem.divider());
            switcher.item(UiMenuItem.of("namespace-new", "New namespace…").icon("add")
                    .onClick(NamespaceRoutes.newNamespace()));
            switcher.item(UiMenuItem.link("namespace-manage", "Namespaces & members", NamespaceListPage.NAVIGATE).icon("users"));
            items.add(switcher);
        }
        return items;
    }

    /** The user's stream every page listens to; its events land in the first of the {@link #headerItems()}. */
    public Optional<UiPage.ActiveStream> liveStream() {
        return Optional.ofNullable(taskStream);
    }

    public AdminLayout chatOnly(boolean chatOnly) {
        this.chatOnly = chatOnly;
        return this;
    }

    public AdminLayout contributions(List<AdminMenuContribution.Entry> entries) {
        this.contributed = entries == null ? List.of() : List.copyOf(entries);
        return this;
    }

    public AdminLayout chats(ChatNavigation chatNavigation, UiSession uiSession) {
        this.chatNavigation = chatNavigation;
        this.uiSession = uiSession;
        return this;
    }

    /** The entries of the menu for a page, for a host that shows them in a navigation of its own. */
    public List<UiMenuItem> menuItems(String navigate) {
        return buildMenu(navigate).getItems();
    }

    /**
     * One menu, two faces: the work an everyday user does (chat with its chats folded under it, then what
     * extensions open), and behind Settings what an admin shapes the namespace with. A page under Settings shows the settings alone, with the
     * way back on top, so neither list has to scroll past the other. Which build runs is a detail of the
     * settings; who has none reads it in the everyday menu.
     */
    private UiMenu buildMenu(String navigate) {
        UiMenu menu = UiMenu.of("app-menu", null);
        menu.mode(UiMenu.Mode.RESPONSIVE);
        List<AdminMenuContribution.Entry> settings = chatOnly ? List.of() : List.of(aiGroup(), toolsGroup(),
                dataGroup(), installGroup(), AdminMenuContribution.Entry.of("nav-api", "API", "/admin/api-explorer", "code"));
        Set<String> settingIds = settings.stream().map(AdminMenuContribution.Entry::id).collect(Collectors.toSet());
        List<AdminMenuContribution.Entry> all = new ArrayList<>();
        all.add(AdminMenuContribution.Entry.of(CHAT_ID, "Chat", "/chat", "chat"));
        all.addAll(settings);
        all.addAll(contributed);
        List<AdminMenuContribution.Entry> merged = distinct(all);
        List<AdminMenuContribution.Entry> shaping = merged.stream()
                .filter(entry -> settingIds.contains(entry.id())).toList();
        if (shaping.stream().anyMatch(entry -> leads(entry, navigate))) {
            menu.item(UiMenuItem.link("nav-back", "Back to app", "/chat").icon("arrow-left"));
            shaping.forEach(entry -> menu.item(item(entry, navigate)));
            version(menu);
        } else {
            List<AdminMenuContribution.Entry> everyday = merged.stream()
                    .filter(entry -> !settingIds.contains(entry.id())).toList();
            boolean elsewhere = everyday.stream()
                    .anyMatch(entry -> !CHAT_ID.equals(entry.id()) && leads(entry, navigate));
            everyday.forEach(entry -> menu.item(CHAT_ID.equals(entry.id())
                    ? chat(entry, navigate, !elsewhere) : item(entry, navigate)));
            if (shaping.isEmpty()) {
                version(menu);
            } else {
                menu.item(UiMenuItem.link("nav-settings", "Settings", AgentListPage.NAVIGATE).icon("settings"));
            }
        }
        return menu;
    }

    /**
     * Chat is the fold the chats live in: opening it shows the new chat and the chats, and what else the
     * everyday menu holds stacks beneath it. A host without chats keeps the plain link.
     */
    private UiMenuItem chat(AdminMenuContribution.Entry entry, String navigate, boolean open) {
        List<UiMenuItem> children = new ArrayList<>();
        chatNavigation.newChat().ifPresent(children::add);
        children.addAll(chatNavigation.rows(navigate, uiSession));
        if (children.isEmpty()) return item(entry, navigate);
        UiMenuItem group = UiMenuItem.group(entry.id(), entry.label(), children.toArray(UiMenuItem[]::new));
        if (entry.icon() != null) group.icon(entry.icon());
        return group.open(open);
    }

    private static boolean leads(AdminMenuContribution.Entry entry, String navigate) {
        return entry.isGroup() ? entry.children().stream().anyMatch(child -> isActive(child.href(), navigate))
                : isActive(entry.href(), navigate);
    }

    public static List<AdminMenuContribution.Entry> distinct(List<AdminMenuContribution.Entry> entries) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Map<String, List<AdminMenuContribution.Entry>> groupMembers = new java.util.LinkedHashMap<>();
        java.util.Map<String, AdminMenuContribution.Entry> groups = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> groupIcons = new java.util.HashMap<>();
        List<Object> order = new ArrayList<>();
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

    private static UiMenuItem item(AdminMenuContribution.Entry entry, String navigate) {
        if (!entry.isGroup()) return navItem(entry.id(), entry.label(), entry.href(), entry.icon(), navigate);
        UiMenuItem group = UiMenuItem.group(entry.id(), entry.label());
        if (entry.icon() != null) group.icon(entry.icon());
        for (AdminMenuContribution.Entry child : entry.children()) {
            group.child(navItem(child.id(), child.label(), child.href(), child.icon(), navigate));
        }
        return group.open(group.getChildren().stream().anyMatch(UiMenuItem::isSelected));
    }

    private void version(UiMenu menu) {
        if (versionLabel != null) {
            menu.item(UiMenuItem.of("nav-version", versionLabel).icon("info")
                    .onClick(AboutRoutes.dialog()));
        }
    }

    private static AdminMenuContribution.Entry aiGroup() {
        return AdminMenuContribution.Entry.group("nav-group-ai", "AI", "bot", List.of(
                AdminMenuContribution.Entry.of("nav-agents", "Agents", AgentListPage.NAVIGATE, "bot"),
                AdminMenuContribution.Entry.of("nav-llm-configs", "LLM Configs", LlmConfigListPage.NAVIGATE, "ai"),
                AdminMenuContribution.Entry.of("nav-skills", "Skills", SkillListPage.NAVIGATE, "graduation-cap")));
    }

    private AdminMenuContribution.Entry toolsGroup() {
        List<AdminMenuContribution.Entry> tools = new ArrayList<>();
        tools.add(AdminMenuContribution.Entry.of("nav-tools", "Tools", ToolListPage.NAVIGATE, "tools"));
        if (mcpGateway) {
            tools.add(AdminMenuContribution.Entry.of("nav-mcp", "MCP Servers", "/mcp-gateway", "plug"));
        }
        tools.add(AdminMenuContribution.Entry.of("nav-workflows", "Workflows", "/workflow-admin", "branch"));
        return AdminMenuContribution.Entry.group("nav-group-tools", "Tools", "tools", tools);
    }

    private static AdminMenuContribution.Entry dataGroup() {
        return AdminMenuContribution.Entry.group("nav-group-data", "Data", "database", List.of(
                AdminMenuContribution.Entry.of("nav-vector-stores", "Vector Stores", VectorStoreUiService.PAGE, "database"),
                AdminMenuContribution.Entry.of("nav-memories", "Memory", UserMemoryAdminUiService.PAGE, "brain")));
    }

    private AdminMenuContribution.Entry installGroup() {
        List<AdminMenuContribution.Entry> install = new ArrayList<>();
        if (registry) {
            install.add(AdminMenuContribution.Entry.of("nav-registry", "Registry", "/registry", "package"));
        }
        install.add(AdminMenuContribution.Entry.of("nav-initial-data-updates", "Initial data updates", InitialDataUpdateListPage.NAVIGATE, "refresh"));
        install.add(AdminMenuContribution.Entry.of("nav-extensions", "Extensions", ExtensionListPage.NAVIGATE, "package"));
        return AdminMenuContribution.Entry.group("nav-install", "Install", "download", install);
    }

    private static UiMenuItem navItem(String id, String label, String href, String icon, String navigate) {
        return UiMenuItem.link(id, label, href).icon(icon).selected(isActive(href, navigate));
    }

    private static boolean isActive(String href, String navigate) {
        if (navigate == null) return false;
        if (href.equals(AgentListPage.NAVIGATE) && navigate.startsWith("/admin/sessions")) {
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
