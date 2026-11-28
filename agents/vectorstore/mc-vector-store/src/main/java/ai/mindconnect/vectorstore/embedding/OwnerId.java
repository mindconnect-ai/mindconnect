package ai.mindconnect.vectorstore.embedding;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The user an indexed entity belongs to, as the host names its users: opaque
 * here, it only has to be non-blank. The index is taken without the agents, so
 * it keeps an owner of its own rather than their user id; a host maps its users
 * onto it at its side. In JSON and in the {@code owner_id} column it is the
 * plain value, the form the entries were always stored in.
 */
public record OwnerId(@JsonValue String value) {

    public OwnerId {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("An owner id must not be blank");
        }
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static OwnerId of(String value) {
        return new OwnerId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
