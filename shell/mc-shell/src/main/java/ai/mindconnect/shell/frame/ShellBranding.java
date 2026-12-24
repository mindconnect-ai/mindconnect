package ai.mindconnect.shell.frame;

import java.util.Objects;

/** How a host names and marks the shell: the title in the header and the browser tab, and the logo beside it, if any. */
public record ShellBranding(String title, String logo) {

    public ShellBranding {
        Objects.requireNonNull(title, "title");
    }
}
