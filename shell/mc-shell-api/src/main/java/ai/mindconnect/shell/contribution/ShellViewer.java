package ai.mindconnect.shell.contribution;

import java.util.Objects;

/**
 * Who looks at the shell. The host puts it on every request under this type, so a screen takes it as a
 * {@code @UiValue} parameter and no module asks how the host signs people in.
 */
public record ShellViewer(String id, String name) {

    public ShellViewer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
