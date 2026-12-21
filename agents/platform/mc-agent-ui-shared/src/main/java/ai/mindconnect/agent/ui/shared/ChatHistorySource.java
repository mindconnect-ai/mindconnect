package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;

import java.util.List;

/**
 * Chat UI: a user's chats as entries of a host's side navigation, so the chats are at hand on every page of the
 * host and the chat needs no history drawer of its own there.
 */
public interface ChatHistorySource {

    UiMenuItem newChat();

    /**
     * The rows of the user's chats, newest first, the branches of the chat {@code navigate} shows under their
     * parent. The UI session only tells which chats this browser has not opened yet; nothing is stored in it.
     */
    List<UiMenuItem> rows(UserId user, String navigate, UiSession uiSession);
}
