package ai.mindconnect.shell.demo.issues;

import ai.mindconnect.shell.contribution.ShellSubject;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** The issue screens: the list, and the form for a new issue, which may be about a subject of another module. */
@UiEndpoint(name = "Issue", value = IssueUiService.LIST)
public class IssueUiService {

    public static final String LIST = "/issues";
    public static final String NEW = LIST + "/new";

    private static final String FORM_ID = "issue-form";

    private final IssueRepository issues;
    private final AtomicInteger created = new AtomicInteger();

    public IssueUiService(IssueRepository issues) {
        this.issues = issues;
    }

    /** The address of the form for a new issue about {@code subject}. */
    public static String newAbout(ShellSubject subject) {
        return NEW + "?subjectType=" + subject.type() + "&subjectId=" + subject.id();
    }

    @UiGet
    public UiPage list() {
        UiTable table = UiTable.of("issues", "Issues")
                .column(UiTable.Column.text("id", "Id"))
                .column(UiTable.Column.text("title", "Title"))
                .column(UiTable.Column.text("about", "About"))
                .action(UiAction.primary("new-issue", "New issue").icon("add").onClick(UiTrigger.go(NEW)));
        for (Issue issue : issues.all()) {
            table.row(Map.of("id", issue.id(), "title", issue.title(),
                    "about", issue.about().map(about -> about.type() + " " + about.id()).orElse("")));
        }
        return UiPage.of(LIST, table);
    }

    @UiGet("/new")
    public UiPage form(@UiQuery String subjectType, @UiQuery String subjectId) {
        UiForm form = UiForm.of(FORM_ID, subjectType == null ? "New issue" : "New issue about " + subjectType + " " + subjectId)
                .field(UiField.text("title", "Title", null).asEditable().asRequired())
                .field(UiField.hidden("subjectType", subjectType))
                .field(UiField.hidden("subjectId", subjectId))
                .action(UiAction.primary("create-issue", "Create").onClick(UiTrigger.api("POST", LIST, FORM_ID)))
                .action(UiAction.secondary("cancel-issue", "Cancel").onClick(UiTrigger.go(LIST)));
        return UiPage.of(subjectType == null ? NEW : NEW + "?subjectType=" + subjectType + "&subjectId=" + subjectId, form);
    }

    @UiPost
    public UiPage create(Map<String, Object> form) {
        Optional<ShellSubject> about = text(form, "subjectType")
                .map(type -> new ShellSubject(type, text(form, "subjectId").orElseThrow()));
        issues.save(new Issue("ISS-" + created.incrementAndGet(), text(form, "title").orElse("Untitled"), about));
        return list();
    }

    private static Optional<String> text(Map<String, Object> form, String field) {
        return Optional.ofNullable(form.get(field)).map(Object::toString).filter(value -> !value.isBlank());
    }
}
