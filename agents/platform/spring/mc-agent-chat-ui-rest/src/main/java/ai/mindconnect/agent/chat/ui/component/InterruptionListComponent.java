package ai.mindconnect.agent.chat.ui.component;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPatch;

/**
 * The open questions of a chat: one card each ({@link InterruptionCardComponent}), in a list of
 * their own below the conversation. The conversation is redrawn as a whole while a question waits;
 * nothing of that reaches this list, so a reply being typed stays.
 *
 * <p>A card is named by its question, not by the call that asks: the card of the call's next
 * question is another one.
 */
public final class InterruptionListComponent {

    private InterruptionListComponent() {
    }

    public static UiList render(SessionId chat, List<UiList.Item> cards) {
        UiList list = UiList.of(id(chat), null);
        list.withCssClass("chat-container chat-questions");
        cards.forEach(list::item);
        return list;
    }

    /** Adds the card of a question the page does not show. */
    public static UiPatch append(SessionId chat, UiList.Item card) {
        // A list appended to a list gives it its items.
        return UiPatch.of().patch(UiPatch.Operation.append(id(chat), render(chat, List.of(card))));
    }

    /** Takes the card of a question away. */
    public static UiPatch remove(Interruption question) {
        return UiPatch.of().patch(UiPatch.Operation.remove(cardId(question)));
    }

    /** Makes the page show exactly these cards, whatever it showed. */
    public static UiPatch replace(SessionId chat, List<UiList.Item> cards) {
        return UiPatch.of().patch(UiPatch.Operation.replace(id(chat), render(chat, cards)));
    }

    static String cardId(Interruption question) {
        return "interruption-" + key(question);
    }

    /** What the ids of a card and its parts end with: the call and the message that asks. */
    static String key(Interruption question) {
        return question.id() + "-" + question.messageId();
    }

    private static String id(SessionId chat) {
        return SessionOwnership.channelOf(chat) + "-questions";
    }
}
