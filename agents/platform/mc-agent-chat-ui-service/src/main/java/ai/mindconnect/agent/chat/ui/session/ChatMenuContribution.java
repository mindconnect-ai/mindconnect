package ai.mindconnect.agent.chat.ui.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiMenuItem;

/**
 * Chat UI: the chats of a user in a host's menu, on every page of the host: the Chat group with the new chat and,
 * row for row as the chat's own history draws them, the user's chats. The group takes the place of the host's own
 * link of the same id. It reports a change whenever one of the user's sessions is opened, renamed or deleted or
 * changes its status.
 */
public final class ChatMenuContribution implements MenuContribution {

    public static final String ID = "nav-chat";

    private final SessionManagement sessionManagement;
    private final ChatSessionLifecycle lifecycle;
    private final ChatShellPage shellPage;

    ChatMenuContribution(SessionManagement sessionManagement, ChatSessionLifecycle lifecycle, ChatShellPage shellPage) {
        this.sessionManagement = sessionManagement;
        this.lifecycle = lifecycle;
        this.shellPage = shellPage;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<UiMenuItem> items(MenuRequest request) {
        Optional<UserId> user = request.user();
        if (user.isEmpty()) {
            return List.of();
        }
        List<UiMenuItem> children = new ArrayList<>();
        children.add(shellPage.newChat());
        children.addAll(shellPage.menuRows(lifecycle.chats(user.get())));
        return List.of(UiMenuItem.group(ID, "Chat", children.toArray(UiMenuItem[]::new)).icon("chat").open(true));
    }

    @Override
    public LiveSubscription watch(MenuRequest request, Runnable changed) {
        if (request.user().isEmpty()) {
            return LiveSubscription.NONE;
        }
        Subscription subscription = sessionManagement.listen(request.user().get(), event -> changed.run());
        return subscription::close;
    }
}
