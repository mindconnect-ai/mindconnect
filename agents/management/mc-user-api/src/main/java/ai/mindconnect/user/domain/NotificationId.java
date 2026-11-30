package ai.mindconnect.user.domain;

import ai.mindconnect.agent.EntityId;

/**
 * Identifies one notification, for reading and dismissing it. See {@link EntityId}.
 */
public record NotificationId(String value) implements EntityId {

    public NotificationId {
        EntityId.check(value);
    }
    public static NotificationId of(String value) {
        return new NotificationId(value);
    }

    /** A fresh, unique id. */
    public static NotificationId random() {
        return new NotificationId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
