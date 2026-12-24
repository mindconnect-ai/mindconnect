package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigListPage;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.function.Supplier;

/**
 * mindconnect as applications of the shell: the chat, the agents and the LLM configs in the app bar, what the
 * admin's own header shows in the shell's, and what the screens need in the document. The screens themselves are mounted by the chat's and the admin's own
 * facades, inside the shell's frame.
 */
final class MindconnectShellModule implements ShellModule {

    private static final String CHAT = "chat";
    private static final String AGENTS = "agents";
    private static final String LLM_CONFIGS = "llm-configs";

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
                new ShellApp(LLM_CONFIGS, "LLM configs", "ai", LlmConfigListPage.NAVIGATE));
    }

    @Override
    public List<NavigationEntry> navigation(ShellViewer viewer) {
        return List.of(new NavigationEntry(CHAT, "chat", "Chat", ChatSessionUiService.API, "chat"),
                new NavigationEntry(AGENTS, "agents", "All agents", AgentListPage.NAVIGATE, "bot"),
                new NavigationEntry(AGENTS, "new-agent", "New agent", AgentListPage.NAVIGATE + "/new", "plus"),
                new NavigationEntry(LLM_CONFIGS, "llm-configs", "All LLM configs", LlmConfigListPage.NAVIGATE, "ai"),
                new NavigationEntry(LLM_CONFIGS, "new-llm-config", "New LLM config",
                        LlmConfigListPage.NAVIGATE + "/new", "plus"));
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
