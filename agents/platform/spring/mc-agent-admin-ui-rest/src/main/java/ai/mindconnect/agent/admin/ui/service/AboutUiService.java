package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.BuildInfo;
import ai.mindconnect.agent.admin.ui.route.AboutRoutes;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

/**
 * The About dialog behind the version label at the foot of the sidebar: what
 * build this is and what it changes.
 */
@UiEndpoint(name = "About", value = AboutUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class AboutUiService {

    public static final String API = "/admin/api/about";

    static final String DIALOG_ID = "about-dialog";

    private final BuildInfo info;

    public AboutUiService(BuildInfo info) {
        this.info = info;
    }

    @UiGet
    public UiPatch open() {
        UiDialog dialog = UiDialog.of(info.isKnown() ? "Version " + info.version() : "About", null, body());
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    @UiPost("/close")
    public UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private UiStack body() {
        var build = UiDetail.of("about-build", "This server");
        if (info.isKnown()) {
            build.field(UiField.text("version", "Version", info.version()));
            if (info.builtAt() != null) build.field(UiField.text("built", "Built", info.builtAt()));
            if (info.commit() != null) build.field(UiField.text("commit", "Commit", info.commit()));
            if (info.branch() != null) build.field(UiField.text("branch", "Branch", info.branch()));
        } else {
            build.field(UiField.text("version", "Version",
                    "unknown — not a packaged build (started from the IDE?)"));
        }
        var stack = UiStack.of("about-stack").child(build);
        String section = info.changelogSection();
        stack.child(section != null
                ? UiMarkdown.of("about-changelog", section)
                : UiText.of("This build carries no changelog."));
        stack.child(UiAction.secondary("about-close", "Close").icon("close")
                .dispatch("POST", AboutRoutes.CLOSE.url()));
        return stack;
    }
}
