package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.api.service.TaskMonitor;
import ai.mindconnect.agent.admin.service.UserStream;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.admin.ui.shell.ExtensionMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorComponent;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.admin.ui.shell.NotificationComponent;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.user.port.in.NotificationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Admin UI shell: builds the per-request admin layout (menu, namespace switcher, bell, task badge,
 * brand) from the signed-in user.
 */
@Component
public class AdminLayoutFactory {

    private final boolean authEnabled;
    private final BuildInfo buildInfo;
    private final TaskMonitor taskMonitor;
    private final ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin;
    private final ObjectProvider<RegistryService> registryService;
    private final ObjectProvider<NamespaceService> namespaceService;
    private final ObjectProvider<ScopeSupplier> scope;
    private final BrandingProperties branding;
    private final ObjectProvider<HostNamespaceResolver> hostNamespaceResolver;
    private final ObjectProvider<NotificationService> notifications;
    private final ObjectProvider<AdminMenuContribution> contributions;
    private final ObjectProvider<ExtensionService> extensions;

    public AdminLayoutFactory(@Value("${mindconnect.auth.enabled:false}") boolean authEnabled,
                              BuildInfo buildInfo,
                              Optional<TaskMonitor> taskMonitor,
                              ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin,
                              ObjectProvider<RegistryService> registryService,
                              ObjectProvider<NamespaceService> namespaceService,
                              ObjectProvider<ScopeSupplier> scope,
                              BrandingProperties branding,
                              ObjectProvider<HostNamespaceResolver> hostNamespaceResolver,
                              ObjectProvider<NotificationService> notifications,
                              ObjectProvider<AdminMenuContribution> contributions,
                              ObjectProvider<ExtensionService> extensions) {
        this.contributions = contributions;
        this.extensions = extensions;
        this.notifications = notifications;
        this.branding = branding;
        this.hostNamespaceResolver = hostNamespaceResolver;
        this.authEnabled = authEnabled;
        this.buildInfo = buildInfo;
        this.taskMonitor = taskMonitor.orElse(null);
        this.mcpRegistryAdmin = mcpRegistryAdmin;
        this.registryService = registryService;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    public UiPage wrap(UiPage page) {
        return isScreen(page) ? current().withLayout(page) : page;
    }

    static boolean isScreen(UiPage page) {
        UiNode root = page.getNode();
        return root != null && !AdminLayoutAdvice.LAYOUT_ID.equals(root.getId());
    }

    public AdminLayout current() {
        AdminLayout layout = new AdminLayout(currentUserName(), authEnabled, buildInfo.label(),
                taskMonitor == null ? null : TaskMonitorComponent.badge(taskMonitor.taskCount(requestNamespaceOrNullForAll())),
                UiPage.ActiveStream.of(UserStream.CHANNEL_ID, UserStream.STREAM_URL,
                        "Live updates", "/admin/agents"),
                mcpRegistryAdmin.getIfAvailable() != null,
                registryService.getIfAvailable() != null);
        layout.brand(currentBrand());
        boolean admin = shapesCurrentNamespace();
        layout.chatOnly(!admin);
        layout.contributions(menuEntries(contributions.orderedStream()
                .flatMap(contribution -> contribution.entries(admin).stream())
                .toList(), admin));
        notificationBell().ifPresent(layout::notifications);
        namespaceSwitch().ifPresent(layout::namespaces);
        return layout;
    }

    private List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> fromBeans, boolean admin) {
        ExtensionService known = extensions.getIfAvailable();
        if (known == null) return fromBeans;
        try {
            return menuEntries(fromBeans, known.list(), admin);
        } catch (IllegalStateException noScope) {
            return fromBeans;
        }
    }

    static List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> fromBeans,
                                                         List<ExtensionService.Status> statuses, boolean admin) {
        List<AdminMenuContribution.Entry> all = new ArrayList<>(fromBeans);
        all.addAll(ExtensionMenuContribution.entries(statuses, admin));
        java.util.Set<String> hidden = ExtensionService.hiddenMenuEntries(statuses);
        return withoutHiddenEntriesAndEmptyGroups(all, hidden::contains);
    }

    static List<AdminMenuContribution.Entry> withoutHiddenEntriesAndEmptyGroups(List<AdminMenuContribution.Entry> entries, Predicate<String> hidden) {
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
        NotificationService service = notifications.getIfAvailable();
        if (service == null) return Optional.empty();
        return currentUserId().map(user ->
                NotificationComponent.badge(service.unreadCount(user), service.hasActionRequired(user)));
    }

    private boolean shapesCurrentNamespace() {
        NamespaceService service = namespaceService.getIfAvailable();
        ScopeSupplier current = scope.getIfAvailable();
        if (service == null || current == null) return true;
        return currentUserId().map(user -> service.isAdmin(user, current.namespace())).orElse(true);
    }

    Optional<AdminLayout.NamespaceSwitch> namespaceSwitch() {
        NamespaceService service = namespaceService.getIfAvailable();
        ScopeSupplier current = scope.getIfAvailable();
        if (service == null || current == null) return Optional.empty();
        UserId user = currentUserId().orElse(null);
        if (user == null) return Optional.empty();
        Namespace active = current.namespace();
        HostNamespaceResolver namespacesServedByHost = hostNamespaceResolver.getIfAvailable(HostNamespaceResolver::none);
        List<NamespaceDefinition> mine = namespacesServedByHost.servedOf(addressBarHostOrNull(), service.forUser(user), service);
        String activeLabel = mine.stream().filter(ns -> ns.id().equals(active)).map(NamespaceDefinition::label)
                .findFirst().orElse(active.value());
        return Optional.of(new AdminLayout.NamespaceSwitch(active.value(), activeLabel,
                mine.stream().map(ns -> new AdminLayout.NamespaceSwitch.Entry(ns.id().value(), ns.label())).toList()));
    }

    private AdminLayout.Brand currentBrand() {
        Branding resolved = branding.resolve(addressBarHostOrNull());
        return new AdminLayout.Brand(resolved.title(), resolved.logo(), resolved.logoHref());
    }

    private static String addressBarHostOrNull() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }

    private Namespace requestNamespaceOrNullForAll() {
        ScopeSupplier current = scope.getIfAvailable();
        return current == null ? null : current.namespace();
    }

    private String currentUserName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof OidcUser user) {
            String name = user.getPreferredUsername();
            if (name == null || name.isBlank()) name = user.getFullName();
            if (name != null && !name.isBlank()) return name;
        }
        return "user";
    }

    private static Optional<UserId> currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof OidcUser user
                && user.getPreferredUsername() != null && !user.getPreferredUsername().isBlank()) {
            return Optional.of(UserId.of(user.getPreferredUsername()));
        }
        return Optional.empty();
    }
}
