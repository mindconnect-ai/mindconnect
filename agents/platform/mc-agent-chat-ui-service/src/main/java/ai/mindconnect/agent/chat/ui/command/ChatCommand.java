package ai.mindconnect.agent.chat.ui.command;

import ai.mindconnect.ui.endpoint.UiResponse;

/**
 * Chat UI: one command a person types into the composer as a line that begins with a slash. It acts on the chat
 * without the model being asked; a module adds one of its own by contributing it to the plugin registry under this
 * type.
 */
public interface ChatCommand {

    String GROUP = "Commands";

    /** The name as it is typed, with its slash and without spaces: {@code /compress}. */
    String name();

    String description();

    UiResponse run(ChatCommandRequest request);
}
