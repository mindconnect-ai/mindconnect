package ai.mindconnect.agent.loop.domain;

import java.util.UUID;

/**
 * Identifies a turn — one request of a user and everything the agent does to answer it. It takes any
 * string: turn ids stored by earlier versions are read as they are.
 */
public record TurnId(String value) {

    public static TurnId of(String value) {
        return new TurnId(value);
    }

    /** A fresh id, for a turn that is about to be started. */
    public static TurnId random() {
        return new TurnId(UUID.randomUUID().toString());
    }

    @Override
    public String toString() {
        return value;
    }
}
