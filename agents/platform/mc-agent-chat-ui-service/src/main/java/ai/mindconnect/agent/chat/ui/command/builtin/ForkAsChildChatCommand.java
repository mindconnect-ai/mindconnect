package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Chat UI: {@code /fork-as-child} branches the chat off into a chat under it and shows that one, as "Branch off" does. */
public final class ForkAsChildChatCommand implements ChatCommand {

    private final ChatSessionLifecycle lifecycle;

    public ForkAsChildChatCommand(ChatSessionLifecycle lifecycle) {
        this.lifecycle = lifecycle;
    }

    @Override
    public String name() {
        return "/fork-as-child";
    }

    @Override
    public String description() {
        return "Branch off into a chat under this one";
    }

    @Override
    public UiResponse run(ChatCommandRequest request) {
        ManagedSession child = lifecycle.forkAsChild(request.chat().sessionId());
        return UiResponse.navigate(ChatSessionRoutes.GET_SESSION.url(child.id().value()));
    }
}
