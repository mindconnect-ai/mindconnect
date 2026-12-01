package ai.mindconnect.adminui.ui;

import ai.mindconnect.adminui.branding.Branding;
import ai.mindconnect.adminui.branding.BrandingProperties;
import ai.mindconnect.adminui.service.TaskMonitor;
import ai.mindconnect.adminui.service.UserStream;
import ai.mindconnect.adminui.ui.component.TaskMonitorComponent;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.adminui.ui.component.NotificationsComponent;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.user.port.in.NotificationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final ObjectProvider<HostNamespaces> hostNamespaces;
    /** Present when this host keeps notifications — then the header carries the bell. */
    private final ObjectProvider<NotificationService> notifications;
    private final ObjectProvider<AdminMenuContribution> contributions;
    /** Present when this host knows its extensions; entries of extensions switched off here are left out. */
    private final ObjectProvider<ExtensionService> extensions;

    @Autowired
    public AdminLayoutFactory(@Value("${mindconnect.auth.enabled:false}") boolean authEnabled,
                              BuildInfo buildInfo,
                              Optional<TaskMonitor> taskMonitor,
                              ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin,
                              ObjectProvider<RegistryService> registryService,
                              ObjectProvider<NamespaceService> namespaceService,
                              ObjectProvider<ScopeSupplier> scope,
                              BrandingProperties branding,
                              ObjectProvider<HostNamespaces> hostNamespaces,
                              ObjectProvider<NotificationService> notifications,
                              ObjectProvider<AdminMenuContribution> contributions,
                              ObjectProvider<ExtensionService> extensions) {
        this.contributions = contributions;
        this.extensions = extensions;
        this.notifications = notifications;
        this.branding = branding;
        this.hostNamespaces = hostNamespaces;
        this.authEnabled = authEnabled;
        this.buildInfo = buildInfo;
        this.taskMonitor = taskMonitor.orElse(null);
        this.mcpRegistryAdmin = mcpRegistryAdmin;
        this.registryService = registryService;
        this.namespaceService = namespaceService;
        this.scope = scope;
    }

    /** A host without namespaces and without branding: no switcher, the shipped name in the header. */
    public AdminLayoutFactory(boolean authEnabled,
                              BuildInfo buildInfo,
                              Optional<TaskMonitor> taskMonitor,
                              ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin,
                              ObjectProvider<RegistryService> registryService) {
        this(authEnabled, buildInfo, taskMonitor, mcpRegistryAdmin, registryService, none(), none(),
                new BrandingProperties(), none(), none(), none(), none());
    }

    /**
     * Layout for the user currently in the {@link SecurityContextHolder}.
     * Every page names the user's stream, badge or no badge: the stream
     * carries the session events even where there is no task queue to show.
     */
    public AdminLayout current() {
        AdminLayout layout = new AdminLayout(currentUserName(), authEnabled, buildInfo.label(),
                taskMonitor == null ? null : TaskMonitorComponent.badge(taskMonitor.counts(currentNamespace())),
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
     * Beans' entries before the manifests', so a bean's entry wins over a
     * manifest's with the same id. Off a bound scope the beans' entries stand as contributed.
     */
    private List<AdminMenuContribution.Entry> menuEntries(List<AdminMenuContribution.Entry> fromBeans, boolean admin) {
        ExtensionService known = extensions.getIfAvailable();
        if (known == null) return distinct(fromBeans);
        List<ExtensionService.Status> statuses;
        try {
            statuses = known.list();
        } catch (IllegalStateException noScope) {
            return distinct(fromBeans);
        }
        List<AdminMenuContribution.Entry> all = new ArrayList<>(fromBeans);
        all.addAll(ExtensionMenuContribution.entries(statuses, admin));
        java.util.Set<String> hidden = ExtensionService.hiddenMenuEntries(statuses);
        return visible(distinct(all), hidden::contains);
    }

    /**
     * Every id once, the first occurrence winning. A group keeps its first
     * occurrence's label; later occurrences only add members.
     */
    static List<AdminMenuContribution.Entry> distinct(List<AdminMenuContribution.Entry> entries) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Map<String, List<AdminMenuContribution.Entry>> groupMembers = new java.util.LinkedHashMap<>();
        java.util.Map<String, AdminMenuContribution.Entry> groups = new java.util.LinkedHashMap<>();
        List<Object> order = new ArrayList<>();   // links, and group ids, in first-seen order
        for (AdminMenuContribution.Entry entry : entries) {
            if (!entry.isGroup()) {
                if (seen.add(entry.id())) order.add(entry);
                continue;
            }
            if (!groups.containsKey(entry.id())) {
                groups.put(entry.id(), entry);
                order.add(entry.id());
            }
            List<AdminMenuContribution.Entry> members = groupMembers.computeIfAbsent(entry.id(), id -> new ArrayList<>());
            for (AdminMenuContribution.Entry child : entry.children()) {
                if (seen.add(child.id())) members.add(child);
            }
        }
        List<AdminMenuContribution.Entry> kept = new ArrayList<>();
        for (Object item : order) {
            if (item instanceof AdminMenuContribution.Entry link) {
                kept.add(link);
            } else {
                AdminMenuContribution.Entry group = groups.get((String) item);
                List<AdminMenuContribution.Entry> members = groupMembers.get(group.id());
                if (!members.isEmpty()) {
                    kept.add(new AdminMenuContribution.Entry(group.id(), group.label(), null, group.icon(), members));
                }
            }
        }
        return kept;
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
                NotificationsComponent.badge(service.unreadCount(user), service.hasActionRequired(user)));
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
        // Only the namespaces of this host's brand: an alternative the page would refuse is worse than none.
        List<NamespaceDefinition> mine = service.forUser(user, hostNamespace().orElse(null));
        String activeLabel = mine.stream().filter(ns -> ns.id().equals(active)).map(NamespaceDefinition::label)
                .findFirst().orElse(active.value());
        return Optional.of(new AdminLayout.NamespaceSwitch(active.value(), activeLabel,
                mine.stream().map(ns -> new AdminLayout.NamespaceSwitch.Entry(ns.id().value(), ns.label())).toList()));
    }

    /** The namespace the host of this request stands for, if it stands for one. */
    private Optional<Namespace> hostNamespace() {
        HostNamespaces byHost = hostNamespaces.getIfAvailable();
        return byHost == null ? Optional.empty() : byHost.namespaceOf(currentHost());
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

    private static <T> ObjectProvider<T> none() {
        return new ObjectProvider<>() {
            @Override public T getIfAvailable() { return null; }
            @Override public java.util.stream.Stream<T> stream() { return java.util.stream.Stream.empty(); }
            @Override public java.util.stream.Stream<T> orderedStream() { return java.util.stream.Stream.empty(); }
        };
    }
}
