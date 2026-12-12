package ai.mindconnect.agent.chat.ui.component;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.ui.shared.ChatHostLinks;
import ai.mindconnect.agent.chat.ui.rest.RunningTurnUiController;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiTrigger;

/** The "…" button over a chat: the exits from it — its parent, its agent, the host's tools — and branching off. */
public final class ChatOverflowMenu {

    private ChatOverflowMenu() {
    }

    public static UiMenuButton of(ManagedSession session, ChatHostLinks links) {
        SessionId sessionId = session.id();
        List<UiMenuItem> items = new ArrayList<>();
        if (session.parentId().isPresent()) {
            items.add(UiMenuItem.link("parent", "Parent session",
                    "/chat/sessions/" + session.parentId().orElseThrow().value()).icon("arrow-up"));
        }
        // A deleted agent has no page to go back to.
        boolean deleted = session.agent().flatMap(SessionAgent::outdated)
                .filter(SessionAgent.Outdated.AGENT_DELETED::equals).isPresent();
        if (!deleted && session.agentId().isPresent()) {
            String back = links.backHref(session.agentId().get(), sessionId);
            if (back != null) {
                items.add(UiMenuItem.link("back", "Back to agent", back).icon("back"));
            }
        }
        for (var tool : links.sessionTools(sessionId)) {
            items.add(UiMenuItem.of(tool.id(), tool.label()).icon(tool.icon())
                    .onClick(UiTrigger.api("GET", tool.url())));
        }
        // Always: a chat branches off whether or not a turn runs in it.
        items.add(UiMenuItem.of("chat-branch-off", "Branch off").icon("git-branch")
                .onClick(trigger(on(RunningTurnUiController.class).branchOff(sessionId.value(), null))));
        UiMenuButton button = UiMenuButton.of("chat-overflow");
        button.icon("more");
        items.forEach(button::item);
        return button;
    }
}
