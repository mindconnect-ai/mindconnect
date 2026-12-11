package ai.mindconnect.agent.chat.ui.component;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;

/**
 * The hint over a chat whose stored agent changed since the chat began: the chat keeps running on the
 * agent as it was, and a new session with this history can be started on the agent as it is now. Shown
 * on every opening while it holds; dismissing it hides it for this view only.
 */
public final class AgentChangedNotice {

    public static final String ID = "chat-agent-notice";

    private AgentChangedNotice() {
    }

    /** Empty while the chat's agent is as the chat took it, and for a chat on no stored agent. */
    public static Optional<UiNode> of(ManagedSession session) {
        SessionAgent agent = session.agent().orElse(null);
        if (agent == null || agent.outdated().isEmpty()) {
            return Optional.empty();
        }
        String name = agent.definition().name();
        boolean deleted = agent.outdated().get() == SessionAgent.Outdated.AGENT_DELETED;
        String text = deleted
                ? "The agent “" + name + "” was deleted after this session began. This session keeps running on "
                        + "the agent as it was."
                : "The agent “" + name + "” has changed since this session began. This session keeps running on "
                        + "the agent as it was.";
        if (!deleted && agent.changedInSession()) {
            text += " A new session runs on the agent as it is now: what was changed in this chat — model, "
                    + "prompt, tools, sub-agents — is not carried over.";
        }
        List<UiNode> buttons = new ArrayList<>();
        if (!deleted) {
            buttons.add(UiAction.primary(ID + "-start", "Start a new session with this history").icon("refresh")
                    .onClick(trigger(on(ChatUiController.class).startOnCurrentAgent(session.id().value(), null))));
        }
        buttons.add(UiAction.secondary(ID + "-dismiss", "Dismiss")
                .onClick(UiTrigger.patch(UiPatch.Operation.remove(ID))));
        var actions = UiStack.of(buttons.toArray(UiNode[]::new))
                .direction(UiStack.Direction.HORIZONTAL).gap(8);
        var notice = UiStack.of(UiText.of(ID + "-text", text), actions);
        notice.setId(ID);
        notice.withCssClass(ID);
        return Optional.of(notice);
    }
}
