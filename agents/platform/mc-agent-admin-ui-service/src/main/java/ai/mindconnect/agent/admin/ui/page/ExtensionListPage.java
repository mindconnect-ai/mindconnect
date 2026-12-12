package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.ExtensionListComponent;
import ai.mindconnect.extension.adapter.classpath.ClasspathAudit;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.Map;

/**
 * The Extensions screen at {@code /admin/extensions}: what the classpath
 * brought along, and whether each of it is on in the namespace at hand.
 */
public final class ExtensionListPage extends AdminPage {

    /** The page URL; the UI service answers JSON on the same URL. */
    public static final String NAVIGATE = "/admin/extensions";

    private final List<ExtensionService.Status> extensions;
    private final List<ExtensionRegistry.Problem> problems;
    private final Classpath classpath;
    private final boolean inBrandNamespace;

    /**
     * What a look at the classpath found beside the extensions' own state.
     *
     * @param unmanaged jars no manifest claims
     * @param reports   each extension's contribution check, by extension id; empty where nothing checks
     */
    public record Classpath(List<ClasspathAudit.UnmanagedJar> unmanaged, Map<String, ContributionChecker.Report> reports) {
    }

    public ExtensionListPage(List<ExtensionService.Status> extensions, List<ExtensionRegistry.Problem> problems,
                          Classpath classpath, boolean inBrandNamespace) {
        this.extensions = extensions;
        this.problems = problems;
        this.classpath = classpath;
        this.inBrandNamespace = inBrandNamespace;
    }

    @Override
    public UiPage render() {
        return UiPage.of(NAVIGATE,
                new ExtensionListComponent(extensions, problems, classpath.unmanaged(), classpath.reports(),
                        inBrandNamespace).render());
    }
}
