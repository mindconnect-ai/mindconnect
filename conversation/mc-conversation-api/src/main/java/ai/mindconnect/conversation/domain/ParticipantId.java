package ai.mindconnect.conversation.domain;


/** Identifies a participant within its conversation. In JSON an id is its value. */
public record ParticipantId(String value) {

    public ParticipantId {
        IdFormat.checked(value);
    }
    public static ParticipantId of(String value) {
        return new ParticipantId(value);
    }

    /** A fresh, unique id. */
    public static ParticipantId random() {
        return new ParticipantId(IdFormat.random());
    }

    @Override
    public String toString() {
        return value;
    }
}
