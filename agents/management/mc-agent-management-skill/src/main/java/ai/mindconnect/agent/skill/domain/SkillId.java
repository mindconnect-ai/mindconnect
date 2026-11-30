package ai.mindconnect.agent.skill.domain;

import ai.mindconnect.agent.EntityId;

/**
 * Identifies one stored skill. See {@link EntityId}: the value is a safe file
 * name, and in JSON an id is its plain value.
 */
public record SkillId(String value) implements EntityId {

    public SkillId {
        EntityId.check(value);
    }
    public static SkillId of(String value) {
        return new SkillId(value);
    }

    /** A fresh, unique id. */
    public static SkillId random() {
        return new SkillId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
