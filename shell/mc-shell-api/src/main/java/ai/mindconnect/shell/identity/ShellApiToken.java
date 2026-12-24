package ai.mindconnect.shell.identity;

import java.time.Instant;
import java.util.Objects;

/** A personal API token as its owner sees it afterwards: by name and by the first characters of its secret. */
public record ShellApiToken(String id, String name, String hint, Instant createdAt) {

    public ShellApiToken {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
