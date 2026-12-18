package ai.mindconnect.credentials.domain;

import ai.mindconnect.agent.EntityId;

/** Identifies one stored connection. See {@link EntityId}. */
public record ConnectionId(String value) implements EntityId {

    public ConnectionId {
        EntityId.check(value);
    }
    public static ConnectionId of(String value) {
        return new ConnectionId(value);
    }

    public static ConnectionId random() {
        return new ConnectionId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
