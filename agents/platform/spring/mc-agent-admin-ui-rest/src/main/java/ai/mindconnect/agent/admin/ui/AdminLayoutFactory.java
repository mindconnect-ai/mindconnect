package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.Branding;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.service.TaskMonitor;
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
 * Builds a per-request {@link AdminLayout} from the current security context,
 * so no page constructor carries the {@code OidcUser}.
 */
@Component
public class AdminLayoutFactory {

    private final boolean authEnabled;
    private final BuildInfo buildInfo;
    /** Absent when the host runs no task queue; the header then has no badge. */
    private final TaskMonitor taskMonitor;
    /** Present when this host has an MCP gateway to administer. */
    private final ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin;
    /** Present when this host has registries to browse. */
    private final ObjectProvider<RegistryService> registryService;
    /** Present when this host has namespaces — then the header carries the switcher. */
    private final ObjectProvider<NamespaceService> namespaceService;
    /** Where the request works — bound by the scope filter; the switcher marks it as active. */
    private final ObjectProvider<ScopeSupplier> scope;
    /**
     * What this installation calls itself. Read per request rather than held
     * as a value: with {@code mindconnect.branding.switch} the answer depends
     * on the host in the address bar, and one process can serve two brands.
     */
    private final BrandingProperties branding;
    /** Which host stands for which namespace; absent on a host that does not bind any. */
    private final ObjectProvider<HostNamespaceResolver> hostNamespaceResolver;
    /** Present when this host keeps notifications — then the header carries the bell. */
    private final ObjectProvider<NotificationService> notifications;
    private final ObjectProvider<AdminMenuContribution> contributions;
    /** Present when this host knows its extensions; entries of extensions switched off here are left out. */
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

    /**
     * {@code page} in the admin shell of {@link #current()}. A page without a node (dialogs only) and a page
     * already wrapped stay as they are; a page with a node is a screen even when it opens a dialog.
     */
    public UiPage wrap(UiPage page) {
        return isScreen(page) ? current().withLayout(page) : page;
    }

    /** Whether {@code page} is a screen the shell still has to be laid around. */
    static boolean isScreen(UiPage page) {
        UiNode root = page.getNode();
        return root != null && !AdminLayoutAdvice.LAYOUT_ID.equals(root.getId());
    }

    /**
     * Layout for the user currently in the {@link SecurityContextHolder}.
     * Every page names the user's stream, badge or no badge: the stream
     * carries the session events even where there is no task queue to show.
     */
    public AdminLayout current() {
        AdminLayout layout = new AdminLayout(currentUserName(), authEnabled, buildInfo.label(),
                taskMonitor == null ? null : TaskMonitorComponent.badge(taskMonitor.taskCount(currentNamespace())),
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

    /**
     * Beans' entries before the manifests', so a bean's entry wins over a manifest's with the same id.
     * Off a bound scope the beans' entries stand as contributed.
     */
    private List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> fromBeans, boolean admin) {
        ExtensionService known = extensions.getIfAvailable();
        if (known == null) return fromBeans;
        try {
            return menuEntries(fromBeans, known.list(), admin);
        } catch (IllegalStateException noScope) {
            return fromBeans;
        }
    }

    /** The beans' entries, then the manifests', without those the extensions hide; the layout merges them. */
    static List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> fromBeans,
                                                         List<ExtensionService.Status> statuses, boolean admin) {
        List<AdminMenuContribution.Entry> all = new ArrayList<>(fromBeans);
        all.addAll(ExtensionMenuContribution.entries(statuses, admin));
        java.util.Set<String> hidden = ExtensionService.hiddenMenuEntries(statuses);
        return visible(all, hidden::contains);
    }

    /** A group whose children are all hidden goes as well. */
    static List<AdminMenuContribution.Entry> visible(List<AdminMenuContribution.Entry> entries, Predicate<String> hidden) {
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

    /** Absent without notifications, and off a request that carries a user (a scheduled render). */
    private Optional<UiNode> notificationBell() {
        NotificationService service = notifications.getIfAvailable();
        if (service == null) return Optional.empty();
        return currentUserId().map(user ->
                NotificationComponent.badge(service.unreadCount(user), service.hasActionRequired(user)));
    }

    /** Without a namespace service everybody counts as admin. */
    private boolean shapesCurrentNamespace() {
        NamespaceService service = namespaceService.getIfAvailable();
        ScopeSupplier current = scope.getIfAvailable();
        if (service == null || current == null) return true;
        return currentUserId().map(user -> service.isAdmin(user, current.namespace())).orElse(true);
    }

    /** The switcher's content: the namespaces the current user may work in, and the one the request is in. */
    Optional<AdminLayout.NamespaceSwitch> namespaceSwitch() {
        NamespaceService service = namespaceService.getIfAvailable();
        ScopeSupplier current = scope.getIfAvailable();
        if (service == null || current == null) return Optional.empty();
        UserId user = currentUserId().orElse(null);
        if (user == null) return Optional.empty();
        Namespace active = current.namespace();
        // Only the namespaces this address serves: an alternative the switch would refuse is worse than none.
        HostNamespaceResolver byHost = hostNamespaceResolver.getIfAvailable(HostNamespaceResolver::none);
        List<NamespaceDefinition> mine = byHost.servedOf(currentHost(), service.forUser(user), service);
        String activeLabel = mine.stream().filter(ns -> ns.id().equals(active)).map(NamespaceDefinition::label)
                .findFirst().orElse(active.value());
        return Optional.of(new AdminLayout.NamespaceSwitch(active.value(), activeLabel,
                mine.stream().map(ns -> new AdminLayout.NamespaceSwitch.Entry(ns.id().value(), ns.label())).toList()));
    }

    /** The brand for the host this request came in on; the top-level settings when it matches none. */
    private AdminLayout.Brand currentBrand() {
        Branding resolved = branding.resolve(currentHost());
        return new AdminLayout.Brand(resolved.title(), resolved.logo(), resolved.logoHref());
    }

    /** The host in the address bar, or null off a request thread — a scheduled render, a test. */
    private static String currentHost() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }

    /** The namespace the request works in; null (everything) for a host without namespaces. */
    private Namespace currentNamespace() {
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
