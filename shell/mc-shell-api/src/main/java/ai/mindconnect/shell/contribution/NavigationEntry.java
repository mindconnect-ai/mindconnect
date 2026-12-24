package ai.mindconnect.shell.contribution;

import java.util.Objects;

/** A link in the side navigation of the application {@code app}. */
public record NavigationEntry(String app, String id, String label, String href, String icon) {

    public NavigationEntry {
        Objects.requireNonNull(app, "app");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(href, "href");
    }
}
