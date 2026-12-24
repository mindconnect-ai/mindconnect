package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiText;

/** The number of issues in the header, under one id so the live stream can replace it. */
final class IssueBadge {

    static final String ID = "issues-badge";

    private IssueBadge() {
    }

    static UiNode of(int issues) {
        return UiText.of(ID, issues + " issues");
    }
}
