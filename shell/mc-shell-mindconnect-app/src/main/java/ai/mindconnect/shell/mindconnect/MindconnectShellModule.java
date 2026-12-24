package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigListPage;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.tool.ToolListPage;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * mindconnect as applications of the shell: the chat, the agents, the LLM configs and the settings in the app
 * bar, the admin's own menu as their navigation, what the admin's own header shows in the shell's, and what the
 * screens need in the document. The screens themselves are mounted by the chat's and the admin's own
 * facades, inside the shell's frame.
 */
final class MindconnectShellModule implements ShellModule {

    private static final String CHAT = "chat";
    private static final String AGENTS = "agents";
    private static final String LLM_CONFIGS = "llm-configs";
    private static final String SETTINGS = "settings";
    private static final Set<String> APPS = Set.of(CHAT, AGENTS, LLM_CONFIGS, SETTINGS);
    private static final Set<String> FACE_SWITCHES = Set.of("nav-back", "nav-settings");
    private static final List<String> ADMIN_ROOTS = List.of("/admin", "/workflow-admin", "/mcp-gateway", "/registry");

    private final Supplier<AdminLayoutFactory> adminLayout;

    /** A supplier, because the admin UI is built after the shell that this module is part of. */
    MindconnectShellModule(Supplier<AdminLayoutFactory> adminLayout) {
        this.adminLayout = adminLayout;
    }

    @Override
    public String id() {
        return "mindconnect";
    }

    @Override
    public List<ShellApp> apps() {
        return List.of(new ShellApp(CHAT, "Chat", "chat", ChatSessionUiService.API),
                new ShellApp(AGENTS, "Agents", "bot", AgentListPage.NAVIGATE),
                new ShellApp(LLM_CONFIGS, "LLM configs", "ai", LlmConfigListPage.NAVIGATE),
                new ShellApp(SETTINGS, "Settings", "settings", ToolListPage.NAVIGATE));
    }

    /**
     * The admin's own menu for the page: the chats under Chat, and what shapes the namespace under the other
     * three. Its two links between those faces stay out, since the app bar is that switch here.
     */
    @Override
    public List<UiMenuItem> navigationItems(String app, String path, ShellViewer viewer) {
        if (!APPS.contains(app)) {
            return List.of();
        }
        return adminLayoutOfTheRequest().menuItems(path).stream()
                .filter(item -> !FACE_SWITCHES.contains(item.getId())).toList();
    }

    @Override
    public Optional<String> appOf(String path) {
        if (path.startsWith(ChatSessionUiService.API)) return Optional.of(CHAT);
        if (path.startsWith(LlmConfigListPage.NAVIGATE)) return Optional.of(LLM_CONFIGS);
        if (path.startsWith(AgentListPage.NAVIGATE) || path.startsWith("/admin/sessions")) return Optional.of(AGENTS);
        return ADMIN_ROOTS.stream().anyMatch(path::startsWith) ? Optional.of(SETTINGS) : Optional.empty();
    }

    /** Live tasks, the notification bell and the namespace switch, as the admin's own header shows them. */
    @Override
    public List<UiNode> headerItems(ShellViewer viewer) {
        return adminLayoutOfTheRequest().headerItems();
    }

    @Override
    public List<UiPage.ActiveStream> pageStreams(ShellViewer viewer) {
        return adminLayoutOfTheRequest().liveStream().stream().toList();
    }

    /** The themes come ahead of the chat's sheet, whose chat rules win over the generic ones. */
    @Override
    public List<String> stylesheets() {
        return List.of("/css/app.css", "/css/clody.css", "/css/gipiti.css", "/css/sorbet.css", "/css/compact.css",
                "/sui/sui-dark.css", "/css/amethyst.css", "/css/vscode.css", "/css/chat-ui.css");
    }

    @Override
    public List<String> installers() {
        return List.of("/js/mindconnect-installer.js");
    }

    @Override
    public List<String> scripts() {
        return List.of("/js/chat-ui.js", "/js/theme-switch.js", "/js/icon-picker.js", "/js/group-picker.js", "/js/json-viewer-theme.js");
    }

    private AdminLayout adminLayoutOfTheRequest() {
        return adminLayout.get().current(UiSession.inMemory());
    }
}
