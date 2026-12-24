package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Chat UI: {@code /new} starts a chat for the caller and shows it, as "New chat" does. */
public final class NewChatCommand implements ChatCommand {

    private final ChatSessionLifecycle lifecycle;

    public NewChatCommand(ChatSessionLifecycle lifecycle) {
        this.lifecycle = lifecycle;
    }

    @Override
    public String name() {
        return "/new";
    }

    @Override
    public String description() {
        return "Start a new chat";
    }

    @Override
    public UiResponse run(ChatCommandRequest request) {
        ManagedSession created = lifecycle.create(request.user());
        return UiResponse.navigate(ChatSessionRoutes.GET_SESSION.url(created.id().value()));
    }
}
