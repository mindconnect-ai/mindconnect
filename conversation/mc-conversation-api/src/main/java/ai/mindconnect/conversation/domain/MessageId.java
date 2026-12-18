package ai.mindconnect.conversation.domain;


/** Identifies a message within its conversation. In JSON an id is its value. */
public record MessageId(String value) {

    public MessageId {
        IdFormat.checked(value);
    }
    public static MessageId of(String value) {
        return new MessageId(value);
    }

    /** A fresh, unique id. */
    public static MessageId random() {
        return new MessageId(IdFormat.random());
    }

    @Override
    public String toString() {
        return value;
    }
}
