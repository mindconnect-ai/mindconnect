package ai.mindconnect.user.domain;

import ai.mindconnect.agent.EntityId;

/** Identifies one of a user's own tool bindings. See {@link EntityId}. */
public record UserToolId(String value) implements EntityId {

    public UserToolId {
        EntityId.check(value);
    }
    public static UserToolId of(String value) {
        return new UserToolId(value);
    }

    public static UserToolId random() {
        return new UserToolId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
