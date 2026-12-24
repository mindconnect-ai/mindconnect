package ai.mindconnect.shell.contribution;

import ai.mindconnect.ui.model.UiNode;

import java.util.Objects;

/** A panel beside the screen that shows a subject. */
public record SidePanel(String id, String title, UiNode content) {

    public SidePanel {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(content, "content");
    }
}
