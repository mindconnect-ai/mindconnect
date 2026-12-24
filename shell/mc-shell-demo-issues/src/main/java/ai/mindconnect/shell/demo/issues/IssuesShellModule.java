package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.shell.contribution.InitialDataSet;
import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellSubject;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.SidePanel;
import ai.mindconnect.shell.contribution.StreamSource;
import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.List;

/**
 * The issue tracker in the shell: an application of its own, a badge in the header, a live source, and for any
 * subject another module shows the issues about it and the action that opens a new one.
 */
public final class IssuesShellModule implements ShellModule {

    private static final String APP = "issues";

    private final IssueRepository issues = new IssueRepository();

    @Override
    public String id() {
        return APP;
    }

    @Override
    public List<ShellApp> apps() {
        return List.of(new ShellApp(APP, "Issues", "bug", IssueUiService.LIST));
    }

    @Override
    public List<NavigationEntry> navigation(ShellViewer viewer) {
        return List.of(new NavigationEntry(APP, "all", "All issues", IssueUiService.LIST, "list"),
                new NavigationEntry(APP, "new", "New issue", IssueUiService.NEW, "add"));
    }

    @Override
    public List<UiEndpoints> screens() {
        return List.of(IssueBinding.bind(new IssueUiService(issues)));
    }

    @Override
    public List<UiNode> headerItems(ShellViewer viewer) {
        return List.of(IssueBadge.of(issues.all().size()));
    }

    @Override
    public List<UiAction> subjectActions(ShellSubject subject, ShellViewer viewer) {
        return List.of(UiAction.secondary("issue-about-subject", "New issue").icon("add")
                .onClick(UiTrigger.go(IssueUiService.newAbout(subject))));
    }

    @Override
    public List<SidePanel> sidePanels(ShellSubject subject, ShellViewer viewer) {
        UiList about = UiList.of("issues-about-subject-list", null);
        issues.about(subject).forEach(issue -> about.item(UiList.Item.of("about-" + issue.id(), issue.id() + " " + issue.title())));
        return List.of(new SidePanel("issues-about-subject", "Issues", about));
    }

    @Override
    public List<StreamSource> streamSources() {
        return List.of(new IssueStreamSource(issues));
    }

    @Override
    public List<InitialDataSet> initialData() {
        return List.of(new InitialDataSet("classpath*:initial-data/issues/*.properties",
                new IssueInitialDataInstaller(issues)));
    }
}
