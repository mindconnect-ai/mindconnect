package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.StreamSink;
import ai.mindconnect.shell.contribution.StreamSource;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/** Tells every open page about a new issue: the badge in the header counts it and a toast names it. */
final class IssueStreamSource implements StreamSource {

    private final IssueRepository issues;

    IssueStreamSource(IssueRepository issues) {
        this.issues = issues;
    }

    @Override
    public Attachment attach(ShellViewer viewer, StreamSink page) {
        Runnable stop = issues.listen(issue -> page.patch(UiPatch.of()
                .patch(UiPatch.Operation.replace(IssueBadge.ID, IssueBadge.of(issues.all().size())))
                .toast(UiToast.info("New issue: " + issue.title()))));
        return stop::run;
    }
}
