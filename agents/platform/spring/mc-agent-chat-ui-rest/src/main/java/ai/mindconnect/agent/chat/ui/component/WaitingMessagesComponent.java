package ai.mindconnect.agent.chat.ui.component;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.agent.chat.ui.rest.RunningTurnUiController;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;

/**
 * What the user said in a chat that no turn has taken up yet, above the composer: a message said
 * into the running turn, which waits for its next step, and one sent for after the turn. Each can be
 * taken back until it is taken up. Drawn whole every time — the list is short and the store is the truth.
 */
public final class WaitingMessagesComponent {

    /** How much of a message the line shows. */
    private static final int SHOWN = 80;

    private WaitingMessagesComponent() {
    }

    public static UiList render(SessionId chat, List<WaitingMessage> waitingMessages) {
        UiList list = UiList.of(id(chat), null);
        list.withCssClass("chat-waiting");
        waitingMessages.forEach(message -> list.item(item(chat, message)));
        return list;
    }

    /** Makes the page show exactly these messages, whatever it showed. */
    public static UiPatch replace(SessionId chat, List<WaitingMessage> waitingMessages) {
        return UiPatch.of().patch(UiPatch.Operation.replace(id(chat), render(chat, waitingMessages)));
    }

    private static UiList.Item item(SessionId chat, WaitingMessage message) {
        String when = message.kind() == WaitingMessage.Kind.STEERING
                ? "↪ Waiting for the next step: " : "⏭ After this turn: ";
        return UiList.Item.of(id(chat) + "-" + message.id(), when + shortened(message.text()))
                .action(UiAction.icon("withdraw-" + message.id(), "Take back").icon("x")
                        .onClick(trigger(on(RunningTurnUiController.class)
                                .withdrawMessage(chat.value(), message.id(), null))));
    }

    private static String shortened(String text) {
        String line = text.strip().replaceAll("\\s+", " ");
        return line.length() <= SHOWN ? line : line.substring(0, SHOWN) + "…";
    }

    static String id(SessionId chat) {
        return SessionOwnership.channelOf(chat) + "-waiting";
    }
}
