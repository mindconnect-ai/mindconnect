package ai.mindconnect.agent.admin.ui;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.shell.AdminMenu;
import ai.mindconnect.agent.admin.ui.shell.NotificationComponent;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorComponent;
import ai.mindconnect.agent.admin.ui.shell.UserStream;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * Admin UI shell: builds the admin layout of the request being answered (menu, namespace switcher, bell, task
 * badge, brand) from the signed-in user and the host in the address bar.
 */
public class AdminLayoutFactory {

    public static final String LAYOUT_ID = "admin-layout";

    private final AdminUiInput input;
    private final ManagementRuntime runtime;
    private final AdminRequest request;
    private final TaskMonitor taskMonitor;
    private final NamespaceOffer namespaceOffer;
    private final AdminMenuFactory menuFactory;

    public AdminLayoutFactory(AdminUiInput input, TaskMonitor taskMonitor, NamespaceOffer namespaceOffer) {
        this.input = input;
        this.runtime = input.runtime();
        this.request = input.request();
        this.taskMonitor = taskMonitor;
        this.namespaceOffer = namespaceOffer;
        this.menuFactory = new AdminMenuFactory(input);
    }

    public UiPage wrap(UiPage page) {
        return isScreen(page) ? current().withLayout(page) : page;
    }

    public static boolean isScreen(UiPage page) {
        UiNode root = page.getNode();
        return root != null && !LAYOUT_ID.equals(root.getId());
    }

    public AdminLayout current() {
        AdminLayout layout = new AdminLayout(request.signedInUserName(), input.host().signInRequired(),
                TaskMonitorComponent.badge(taskMonitor.taskCount(namespaceOffer.current())),
                UiPage.ActiveStream.of(UserStream.CHANNEL_ID, UserStream.STREAM_URL, "Live updates", "/admin/agents"),
                menu(new MenuRequest(request.signedInUser(), shapesCurrentNamespace())));
        layout.brand(currentBrand());
        notificationBell().ifPresent(layout::notifications);
        namespaceSwitch().ifPresent(layout::namespaces);
        return layout;
    }

    /** The menu as it is drawn for {@code menuRequest}, in the namespace the current call works in. */
    public AdminMenu menu(MenuRequest menuRequest) {
        return menuFactory.menu(menuRequest);
    }

    /** Whether {@code user} shapes the namespace the current call works in; nobody signed in shapes it. */
    public boolean shapesCurrentNamespace(Optional<UserId> user) {
        return user.map(signedIn -> namespaceOffer.namespaceService().isAdmin(signedIn, namespaceOffer.current()))
                .orElse(true);
    }

    private Optional<UiNode> notificationBell() {
        Optional<NotificationService> service = notificationService();
        if (service.isEmpty()) return Optional.empty();
        return request.signedInUser().map(user ->
                NotificationComponent.badge(service.get().unreadCount(user), service.get().hasActionRequired(user)));
    }

    private boolean shapesCurrentNamespace() {
        return shapesCurrentNamespace(request.signedInUser());
    }

    Optional<AdminLayout.NamespaceSwitch> namespaceSwitch() {
        UserId user = request.signedInUser().orElse(null);
        if (user == null) return Optional.empty();
        Namespace active = namespaceOffer.current();
        List<NamespaceDefinition> mine = namespaceOffer.servedFor(user);
        String activeLabel = mine.stream().filter(ns -> ns.id().equals(active)).map(NamespaceDefinition::label)
                .findFirst().orElse(active.value());
        return Optional.of(new AdminLayout.NamespaceSwitch(active.value(), activeLabel,
                mine.stream().map(ns -> new AdminLayout.NamespaceSwitch.Entry(ns.id().value(), ns.label())).toList()));
    }

    private AdminLayout.Brand currentBrand() {
        Branding resolved = input.host().branding().resolve(request.addressBarHostOrNull());
        return new AdminLayout.Brand(resolved.title(), resolved.logo(), resolved.logoHref());
    }

    private Optional<NotificationService> notificationService() {
        return runtime.find(NotificationService.class);
    }
}
