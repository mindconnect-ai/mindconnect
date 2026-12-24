package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigListPage;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;

import java.util.List;

/**
 * mindconnect as applications of the shell: the chat, the agents and the LLM configs in the app bar, and what
 * their screens need in the document. The screens themselves are mounted by the chat's and the admin's own
 * facades, inside the shell's frame.
 */
final class MindconnectShellModule implements ShellModule {

    private static final String CHAT = "chat";
    private static final String AGENTS = "agents";
    private static final String LLM_CONFIGS = "llm-configs";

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

    @Override
    public List<String> stylesheets() {
        return List.of("/css/app.css", "/css/chat-ui.css");
    }

    @Override
    public List<String> installers() {
        return List.of("/js/mindconnect-installer.js");
    }

    @Override
    public List<String> scripts() {
        return List.of("/js/chat-ui.js", "/js/icon-picker.js", "/js/group-picker.js", "/js/json-viewer-theme.js");
    }
}
