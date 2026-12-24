package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandCatalog;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

import java.util.List;
import java.util.function.Supplier;

/**
 * Chat UI: the commands the chat brings itself, in the order they are offered. Empty until {@link #assemble}: the
 * composer that offers them is built before the dialogs they open, which redraw that composer.
 */
public final class BuiltInChatCommandList implements Supplier<List<ChatCommand>> {

    private volatile List<ChatCommand> commands = List.of();

    public void assemble(ChatSessionLifecycle lifecycle, ChatAgentCopyEditor agentCopyEditor,
                         ChatDirectoryDialog directoryDialog, ChatSetup setup) {
        this.commands = List.of(new NewChatCommand(lifecycle), new ForkAsChildChatCommand(lifecycle),
                new CompressChatCommand(), new ChangeDirectoryChatCommand(directoryDialog, setup),
                new ModelChatCommand(agentCopyEditor));
    }

    public ChatCommandCatalog catalogWith(Supplier<List<ChatCommand>> contributedCommands, ManagementRuntime runtime) {
        return new ChatCommandCatalog(this, contributedCommands, runtime);
    }

    @Override
    public List<ChatCommand> get() {
        return commands;
    }
}
