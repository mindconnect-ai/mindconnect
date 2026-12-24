package ai.mindconnect.shell.identity;

import java.time.Instant;
import java.util.Objects;

/** Somebody who has signed in to the shell, and when they last did. */
public record ShellUser(String id, String name, String email, Instant lastSignIn) {

    public ShellUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(lastSignIn, "lastSignIn");
    }
}
