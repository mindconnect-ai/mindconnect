package ai.mindconnect.shell.demo.crm;

import ai.mindconnect.shell.contribution.InitialDataSet;
import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellSubject;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiText;

import java.util.List;
import java.util.Optional;

/** The CRM in the shell: an application of its own with the contacts, which it names as subjects for other modules. */
public final class CrmShellModule implements ShellModule {

    public static final String CONTACT = "crm.contact";

    private static final String APP = "crm";
    private static final String CONTACT_PATH = ContactUiService.LIST + "/";

    private final ContactRepository contacts = new ContactRepository();

    @Override
    public String id() {
        return APP;
    }

    @Override
    public List<ShellApp> apps() {
        return List.of(new ShellApp(APP, "CRM", "users", ContactUiService.LIST));
    }

    @Override
    public List<NavigationEntry> navigation(ShellViewer viewer) {
        return List.of(new NavigationEntry(APP, "contacts", "Contacts", ContactUiService.LIST, "users"));
    }

    @Override
    public List<UiEndpoints> screens() {
        return List.of(ContactBinding.bind(new ContactUiService(contacts)));
    }

    @Override
    public List<UiNode> statusItems(ShellViewer viewer) {
        return List.of(UiText.of("crm-status", contacts.all().size() + " contacts"));
    }

    @Override
    public Optional<ShellSubject> subjectOf(String path) {
        if (!path.startsWith(CONTACT_PATH)) return Optional.empty();
        return Optional.of(new ShellSubject(CONTACT, path.substring(CONTACT_PATH.length())));
    }

    @Override
    public List<InitialDataSet> initialData() {
        return List.of(new InitialDataSet("classpath*:initial-data/contacts/*.properties",
                new ContactInitialDataInstaller(contacts)));
    }
}
