package ai.mindconnect.shell.contribution;

import java.util.Objects;

/** An application in the app bar: choosing it opens {@code home} and shows the navigation entries under its id. */
public record ShellApp(String id, String label, String icon, String home) {

    public ShellApp {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(home, "home");
    }
}
