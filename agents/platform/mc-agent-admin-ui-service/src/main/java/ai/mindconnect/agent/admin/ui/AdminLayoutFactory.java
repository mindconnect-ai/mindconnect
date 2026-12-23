package ai.mindconnect.agent.admin.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.ExtensionMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.NotificationComponent;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorComponent;
import ai.mindconnect.agent.admin.ui.shell.UserStream;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.ui.endpoint.UiSession;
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

    public AdminLayoutFactory(AdminUiInput input, TaskMonitor taskMonitor, NamespaceOffer namespaceOffer) {
        this.input = input;
        this.runtime = input.runtime();
        this.request = input.request();
        this.taskMonitor = taskMonitor;
        this.namespaceOffer = namespaceOffer;
    }

    public UiPage wrap(UiPage page, UiSession uiSession) {
        return isScreen(page) ? current(uiSession).withLayout(page) : page;
    }

    public static boolean isScreen(UiPage page) {
        UiNode root = page.getNode();
        return root != null && !LAYOUT_ID.equals(root.getId());
    }

    public AdminLayout current(UiSession uiSession) {
        AdminLayout layout = new AdminLayout(request.signedInUserName(), input.host().signInRequired(),
                input.host().buildInfo().label(),
                TaskMonitorComponent.badge(taskMonitor.taskCount(namespaceOffer.current())),
                UiPage.ActiveStream.of(UserStream.CHANNEL_ID, UserStream.STREAM_URL, "Live updates", "/admin/agents"),
                runtime.find(McpRegistryAdmin.class).isPresent(), input.host().agentRegistryInstalled());
        layout.brand(currentBrand());
        boolean admin = shapesCurrentNamespace();
        layout.chatOnly(!admin);
        layout.contributions(menuEntries(input.extensionInput().menuContributions().stream()
                .flatMap(contribution -> contribution.entries(admin).stream())
                .toList(), admin));
        layout.chats(input.extensionInput().chatNavigation(), uiSession);
        notificationBell().ifPresent(layout::notifications);
        namespaceSwitch().ifPresent(layout::namespaces);
        return layout;
    }

    private List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> contributed, boolean admin) {
        Optional<ExtensionService> known = extensionService();
        if (known.isEmpty()) return contributed;
        try {
            return menuEntries(contributed, known.get().list(), admin);
        } catch (IllegalStateException noScope) {
            return contributed;
        }
    }

    static List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> contributed,
                                                         List<ExtensionService.Status> statuses, boolean admin) {
        List<AdminMenuContribution.Entry> all = new ArrayList<>(contributed);
        all.addAll(ExtensionMenuContribution.entries(statuses, admin));
        Set<String> hidden = ExtensionService.hiddenMenuEntries(statuses);
        return visibleEntries(all, hidden::contains);
    }

    static List<AdminMenuContribution.Entry> visibleEntries(List<AdminMenuContribution.Entry> entries,
                                                            Predicate<String> hidden) {
        List<AdminMenuContribution.Entry> kept = new ArrayList<>();
        for (AdminMenuContribution.Entry entry : entries) {
            if (hidden.test(entry.id())) continue;
            if (!entry.isGroup()) {
                kept.add(entry);
                continue;
            }
            List<AdminMenuContribution.Entry> children = entry.children().stream()
                    .filter(child -> !hidden.test(child.id())).toList();
            if (!children.isEmpty()) {
                kept.add(new AdminMenuContribution.Entry(entry.id(), entry.label(), null, entry.icon(), children));
            }
        }
        return kept;
    }

    private Optional<UiNode> notificationBell() {
        Optional<NotificationService> service = notificationService();
        if (service.isEmpty()) return Optional.empty();
        return request.signedInUser().map(user ->
                NotificationComponent.badge(service.get().unreadCount(user), service.get().hasActionRequired(user)));
    }

    private boolean shapesCurrentNamespace() {
        return request.signedInUser()
                .map(user -> namespaceOffer.namespaceService().isAdmin(user, namespaceOffer.current()))
                .orElse(true);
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

    private Optional<ExtensionService> extensionService() {
        return runtime.find(ExtensionService.class);
    }

    private Optional<NotificationService> notificationService() {
        return runtime.find(NotificationService.class);
    }
}
