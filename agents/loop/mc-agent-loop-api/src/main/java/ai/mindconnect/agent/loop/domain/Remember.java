package ai.mindconnect.agent.loop.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * How long an approved tool call holds beyond itself ({@link InterruptionAnswer#remember()}): for the rest of
 * the {@link #SESSION}. Stored and sent by its {@link #wireName()}, lower case.
 */
public enum Remember {
    SESSION;

    /** The name it is stored and sent under: {@code session}. */
    public String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The value of that wire name; empty for any other. */
    public static Optional<Remember> ofWireName(Object value) {
        for (Remember remember : values()) {
            if (remember.wireName().equals(value)) {
                return Optional.of(remember);
            }
        }
        return Optional.empty();
    }
}
