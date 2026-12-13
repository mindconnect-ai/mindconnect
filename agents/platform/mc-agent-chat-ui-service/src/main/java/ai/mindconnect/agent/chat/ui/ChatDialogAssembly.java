package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.agent.chat.ui.file.ChatFileAccess;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.chat.ui.tool.ChatToolDialog;
import ai.mindconnect.agent.chat.ui.tool.SubAgentTest;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.filestore.port.out.FileStore;

/** Chat UI: the parts behind the page and its dialogs, each built once — sessions, agent copies, tools, directory and files. */
record ChatDialogAssembly(ChatShellPage shellPage, ChatSessionLifecycle lifecycle, ChatAgentCopyEditor agentCopyEditor,
                          ChatComposer composer, ChatToolDialog toolDialog, ChatDirectoryDialog directoryDialog,
                          ChatFileAccess fileAccess) {

    static ChatDialogAssembly of(ChatUiInput input, ChatRuntime chatRuntime, ChatSetup setup, ChatTurnAssembly turn) {
        SessionManagement sessionManagement = chatRuntime.sessionManagement();
        AgentManagement agentManagement = chatRuntime.agentManagement();
        ManagementRuntime runtime = input.runtime();
        DefaultChat defaultChat = new DefaultChat(agentManagement, sessionManagement, input.sessionStarter(),
                runtime.find(AccessGuard.class), setup);
        ChatAgentCopyEditor agentCopyEditor = new ChatAgentCopyEditor(sessionManagement, agentManagement, setup,
                defaultChat);
        ChatComposer composer = new ChatComposer(sessionManagement, agentManagement, input.sessionFileService(),
                turn.runningTurnStreamRegistry(), setup);
        SubAgentTest subAgentTest = new SubAgentTest(sessionManagement, input.sessionTurnService(),
                chatRuntime.turnService());
        return new ChatDialogAssembly(
                new ChatShellPage(sessionManagement, agentManagement, turn.conversationLoader(),
                        turn.streamBusRegistry(), input.sessionTurnService(), setup),
                new ChatSessionLifecycle(sessionManagement, defaultChat), agentCopyEditor, composer,
                new ChatToolDialog(agentCopyEditor, composer, setup, agentManagement, subAgentTest),
                directoryDialog(runtime, input, setup, composer),
                new ChatFileAccess(runtime.get(FileStore.class), sessionManagement, input.sessionOwnership()));
    }

    private static ChatDirectoryDialog directoryDialog(ManagementRuntime runtime, ChatUiInput input, ChatSetup setup,
                                                       ChatComposer composer) {
        WorkingDirBrowser dirBrowser = runtime.find(WorkingDirBrowser.class)
                .orElseGet(() -> new WorkingDirBrowser(setup.workingDirPolicy()));
        SessionDirectoryPolicy directoryPolicy = runtime.find(SessionDirectoryPolicy.class)
                .orElseGet(SessionDirectoryPolicy::unrestricted);
        return new ChatDirectoryDialog(dirBrowser, input.sessionDirectoryChange(), directoryPolicy, composer);
    }
}
