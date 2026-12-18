package ai.mindconnect.conversation.domain;


/** Identifies a conversation. In JSON an id is its value. */
public record ConversationId(String value) {

    public ConversationId {
        IdFormat.checked(value);
    }
    public static ConversationId of(String value) {
        return new ConversationId(value);
    }

    /** A fresh, unique id. */
    public static ConversationId random() {
        return new ConversationId(IdFormat.random());
    }

    @Override
    public String toString() {
        return value;
    }
}
