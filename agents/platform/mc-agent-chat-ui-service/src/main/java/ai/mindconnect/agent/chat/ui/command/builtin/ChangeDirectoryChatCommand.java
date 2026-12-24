package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.ui.endpoint.UiResponse;

/**
 * Chat UI: {@code /cd} with a path makes it the chat's working directory, as "Use" in the directory dialog does and
 * under the same rules; without one it opens that dialog.
 */
public final class ChangeDirectoryChatCommand implements ChatCommand {

    static final String CHOICE_OFF = "Choosing a working directory is switched off here.";

    private final ChatDirectoryDialog directoryDialog;
    private final ChatSetup setup;

    public ChangeDirectoryChatCommand(ChatDirectoryDialog directoryDialog, ChatSetup setup) {
        this.directoryDialog = directoryDialog;
        this.setup = setup;
    }

    @Override
    public String name() {
        return "/cd";
    }

    @Override
    public String description() {
        return "Change the working directory: /cd <path>, or pick one";
    }

    @Override
    public UiResponse run(ChatCommandRequest request) {
        if (!setup.dirChoice()) {
            return UiResponse.patch(NotAppliedToast.of(new IllegalArgumentException(CHOICE_OFF)));
        }
        return UiResponse.patch(request.argument().isEmpty()
                ? directoryDialog.dialog(request.chat())
                : directoryDialog.workIn(request.chat(), request.argument()));
    }
}
