package ai.mindconnect.agent.admin.ui.shell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.agent.admin.ui.extension.ExtensionListPage;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateListPage;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigListPage;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.admin.ui.route.AboutRoutes;
import ai.mindconnect.agent.admin.ui.skill.SkillListPage;
import ai.mindconnect.agent.admin.ui.tool.ToolListPage;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuItem;

/**
 * Admin shell: the side menu. One menu, two faces: the work an everyday user does (chat first, then what modules
 * and extensions contribute), and behind Settings what an admin shapes the namespace with. A page under Settings
 * shows the settings alone, with the way back on top. One entry of the everyday face is drawn alone, the same way,
 * when the contribution that fills it reports a change.
 */
public final class AdminMenu {

    public static final String ID = "app-menu";

    private static final String CHAT_ID = "nav-chat";

    private final boolean chatOnly;
    private final boolean mcpGateway;
    private final boolean registry;
    private final String versionLabel;
    private final List<UiMenuItem> contributed;

    public AdminMenu(boolean chatOnly, boolean mcpGateway, boolean registry, String versionLabel,
                     List<UiMenuItem> contributed) {
        this.chatOnly = chatOnly;
        this.mcpGateway = mcpGateway;
        this.registry = registry;
        this.versionLabel = versionLabel;
        this.contributed = contributed == null ? List.of() : List.copyOf(contributed);
    }

    public UiMenu render(String navigate) {
        UiMenu menu = UiMenu.of(ID, null);
        menu.mode(UiMenu.Mode.RESPONSIVE);
        List<UiMenuItem> shaping = shapingEntries();
        List<UiMenuItem> everyday = everydayEntries();
        shaping.forEach(entry -> select(entry, navigate));
        if (shaping.stream().anyMatch(AdminMenu::leads)) {
            menu.item(UiMenuItem.link("nav-back", "Back to app", "/chat").icon("arrow-left"));
            shaping.forEach(entry -> menu.item(entry.open(isGroup(entry) && leads(entry))));
            version(menu);
            return menu;
        }
        everyday.forEach(entry -> select(entry, navigate));
        for (UiMenuItem entry : everyday) {
            boolean elsewhere = everyday.stream().anyMatch(other -> other != entry && leads(other));
            menu.item(isGroup(entry) ? entry.open(leads(entry) || entry.isOpen() && !elsewhere) : entry);
        }
        if (shaping.isEmpty()) {
            version(menu);
        } else {
            menu.item(UiMenuItem.link("nav-settings", "Settings", AgentListPage.NAVIGATE).icon("settings"));
        }
        return menu;
    }

    /** The everyday entry with this id as {@link #render} draws it, on no page in particular; empty when the menu has none. */
    public Optional<UiMenuItem> everydayEntry(String id) {
        return everydayEntries().stream().filter(entry -> id.equals(entry.getId())).findFirst();
    }

    private List<UiMenuItem> everydayEntries() {
        Set<String> settingIds = settingIds();
        return merged().stream().filter(entry -> !settingIds.contains(entry.getId())).toList();
    }

    private List<UiMenuItem> shapingEntries() {
        Set<String> settingIds = settingIds();
        return merged().stream().filter(entry -> settingIds.contains(entry.getId())).toList();
    }

    private List<UiMenuItem> merged() {
        List<UiMenuItem> all = new ArrayList<>();
        all.add(UiMenuItem.link(CHAT_ID, "Chat", "/chat").icon("chat"));
        all.addAll(settings());
        all.addAll(contributed);
        return distinct(all);
    }

    private Set<String> settingIds() {
        return settings().stream().map(UiMenuItem::getId).collect(Collectors.toSet());
    }

    private List<UiMenuItem> settings() {
        return chatOnly ? List.of() : List.of(aiGroup(), toolsGroup(), dataGroup(), installGroup(),
                UiMenuItem.link("nav-api", "API", "/admin/api-explorer").icon("code"));
    }

    /**
     * Every id once: a link is kept where it came first, groups of one id become one group with the members of
     * all, and a group takes the place of a link of its id.
     */
    public static List<UiMenuItem> distinct(List<UiMenuItem> entries) {
        Set<String> seen = new HashSet<>();
        Map<String, UiMenuItem> links = new HashMap<>();
        Map<String, UiMenuItem> groups = new LinkedHashMap<>();
        Map<String, List<UiMenuItem>> groupMembers = new HashMap<>();
        Map<String, String> groupIcons = new HashMap<>();
        List<String> order = new ArrayList<>();
        for (UiMenuItem entry : entries) {
            String id = entry.getId();
            if (!isGroup(entry)) {
                if (!groups.containsKey(id) && seen.add(id)) {
                    links.put(id, entry);
                    order.add(id);
                }
                continue;
            }
            if (!groups.containsKey(id)) {
                groups.put(id, entry);
                if (links.remove(id) == null) order.add(id);
            }
            if (entry.getIcon() != null) groupIcons.putIfAbsent(id, entry.getIcon());
            List<UiMenuItem> members = groupMembers.computeIfAbsent(id, group -> new ArrayList<>());
            for (UiMenuItem child : entry.getChildren()) {
                if (child.getId() == null || seen.add(child.getId())) members.add(child);
            }
        }
        List<UiMenuItem> kept = new ArrayList<>();
        for (String id : order) {
            UiMenuItem link = links.get(id);
            if (link != null) {
                kept.add(link);
                continue;
            }
            UiMenuItem group = groups.get(id);
            List<UiMenuItem> members = groupMembers.get(id);
            if (!members.isEmpty()) {
                kept.add(UiMenuItem.group(id, group.getLabel(), members.toArray(UiMenuItem[]::new))
                        .icon(groupIcons.get(id)).open(group.isOpen()));
            }
        }
        return kept;
    }

    public static boolean isGroup(UiMenuItem entry) {
        return entry.getChildren() != null && !entry.getChildren().isEmpty();
    }

    private static boolean select(UiMenuItem entry, String navigate) {
        if (isGroup(entry)) {
            boolean leads = false;
            for (UiMenuItem child : entry.getChildren()) {
                leads |= select(child, navigate);
            }
            return leads;
        }
        entry.selected(entry.getHref() != null && isActive(entry.getHref(), navigate));
        return entry.isSelected();
    }

    private static boolean leads(UiMenuItem entry) {
        return isGroup(entry) ? entry.getChildren().stream().anyMatch(AdminMenu::leads) : entry.isSelected();
    }

    private void version(UiMenu menu) {
        if (versionLabel != null) {
            menu.item(UiMenuItem.of("nav-version", versionLabel).icon("info").onClick(AboutRoutes.dialog()));
        }
    }

    private static UiMenuItem aiGroup() {
        return UiMenuItem.group("nav-group-ai", "AI",
                UiMenuItem.link("nav-agents", "Agents", AgentListPage.NAVIGATE).icon("bot"),
                UiMenuItem.link("nav-llm-configs", "LLM Configs", LlmConfigListPage.NAVIGATE).icon("ai"),
                UiMenuItem.link("nav-skills", "Skills", SkillListPage.NAVIGATE).icon("graduation-cap")).icon("bot");
    }

    private UiMenuItem toolsGroup() {
        UiMenuItem toolGroup = UiMenuItem.group("nav-group-tools", "Tools",
                UiMenuItem.link("nav-tools", "Tools", ToolListPage.NAVIGATE).icon("tools")).icon("tools");
        if (mcpGateway) {
            toolGroup.child(UiMenuItem.link("nav-mcp", "MCP Servers", "/mcp-gateway").icon("plug"));
        }
        return toolGroup.child(UiMenuItem.link("nav-workflows", "Workflows", "/workflow-admin").icon("branch"));
    }

    private static UiMenuItem dataGroup() {
        return UiMenuItem.group("nav-group-data", "Data",
                UiMenuItem.link("nav-vector-stores", "Vector Stores", VectorStoreUiService.PAGE).icon("database"),
                UiMenuItem.link("nav-memories", "Memory", UserMemoryAdminUiService.PAGE).icon("brain")).icon("database");
    }

    private UiMenuItem installGroup() {
        List<UiMenuItem> install = new ArrayList<>();
        if (registry) {
            install.add(UiMenuItem.link("nav-registry", "Registry", "/registry").icon("package"));
        }
        install.add(UiMenuItem.link("nav-initial-data-updates", "Initial data updates",
                InitialDataUpdateListPage.NAVIGATE).icon("refresh"));
        install.add(UiMenuItem.link("nav-extensions", "Extensions", ExtensionListPage.NAVIGATE).icon("package"));
        return UiMenuItem.group("nav-install", "Install", install.toArray(UiMenuItem[]::new)).icon("download");
    }

    private static boolean isActive(String href, String navigate) {
        if (navigate == null) return false;
        if (href.equals(AgentListPage.NAVIGATE) && navigate.startsWith("/admin/sessions")) {
            return true;
        }
        return navigate.startsWith(href);
    }
}
