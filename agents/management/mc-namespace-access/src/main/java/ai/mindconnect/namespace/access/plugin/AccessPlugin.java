package ai.mindconnect.namespace.access.plugin;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.access.port.out.AccessAuditListener;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.namespace.access.check.AccessCheck;
import ai.mindconnect.namespace.access.service.AccessAuditLog;
import ai.mindconnect.namespace.access.service.DefaultAccessRules;
import ai.mindconnect.namespace.access.service.GrantAccessRule;
import ai.mindconnect.namespace.access.service.GroupPrincipalResolver;
import ai.mindconnect.namespace.access.service.ListedGroupProvider;
import ai.mindconnect.namespace.access.service.NamespaceGroupProvider;
import ai.mindconnect.namespace.access.service.RuleAccessPolicy;
import ai.mindconnect.namespace.access.service.ScopedAccessGuard;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Who may do what in an installation: the {@link AccessPolicy} of the contributed {@link AccessRule}s and
 * the {@link PrincipalResolver} of the contributed {@link GroupProvider}s, each a default a plugin that
 * provides its own replaces. The installation's rules stand {@link Ordered#LAST}, so that a rule a plugin
 * contributes at the default order is asked before them and may refuse what they would grant; the grants a
 * namespace's managers set on its definitions ({@link GrantAccessRule}) stand between the two. Its group
 * providers name a namespace's managers and overseers, the installation's admins and who may create
 * namespaces; its listener logs what an audit wants; its access guard asks for the scope at hand, and its
 * tool filter takes the tools a session's user may not use from what the model is offered
 * ({@link ScopedAccessGuard#hookInto}). The stores and services that keep definitions and sessions are handed
 * out checked ({@link AccessCheck}); without this plugin nothing is.
 */
public final class AccessPlugin implements Plugin {

    /** Whether a namespace overseer may change another user's session, not only read and delete it. */
    public static final Setting<Boolean> ADMIN_WRITES_FOREIGN_SESSIONS = Setting.flag(
            "access.admin-writes-foreign-sessions",
            "whether a namespace admin may change another user's session, not only read and delete it")
            .defaultsTo(false);

    /**
     * Whether the users of the open default namespace, each a manager of its shared configuration, also
     * oversee each other's sessions: off where several people sign in; the Spring starter turns it on while
     * sign-in is off, where every request is the one dev user.
     */
    public static final Setting<Boolean> OPEN_DEFAULT_NAMESPACE_OVERSEERS = Setting.flag(
            "access.open-default-namespace-overseers",
            "whether the users of the open default namespace oversee each other's sessions")
            .defaultsTo(false);

    /** The installation's admins, by user id or e-mail address, comma-separated; blank for nobody. */
    public static final Setting<String> INSTALLATION_ADMINS = Setting.text("access.installation-admins",
            "the installation's admins, by user id or e-mail address, comma-separated").defaultsTo("");

    /**
     * Who may create namespaces of their own, and so become their admin, by user id or e-mail address,
     * comma-separated; {@value #EVERYBODY} lets every signed-in user, blank nobody but the installation's
     * admins: the installation's namespaces come from its configuration.
     */
    public static final Setting<String> NAMESPACE_CREATORS = Setting.text("access.namespace-creators",
            "who may create namespaces, by user id or e-mail address, comma-separated; * for every signed-in user")
            .defaultsTo("");

    /** In {@link #NAMESPACE_CREATORS}: every signed-in user. */
    public static final String EVERYBODY = "*";

    @Override
    public String name() {
        return "access";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ADMIN_WRITES_FOREIGN_SESSIONS, OPEN_DEFAULT_NAMESPACE_OVERSEERS, INSTALLATION_ADMINS,
                NAMESPACE_CREATORS);
    }

    @Override
    public void install(PluginRegistry registry) {
        // The grants of the namespace's definitions: after the rules of other plugins, before the defaults.
        registry.contribute(AccessRule.class, new GrantAccessRule(() -> registry.find(NamespaceService.class)),
                Ordered.LAST - 1);
        DefaultAccessRules.of(registry.getSetting(ADMIN_WRITES_FOREIGN_SESSIONS))
                .forEach(rule -> registry.contribute(AccessRule.class, rule, Ordered.LAST));
        registry.contribute(GroupProvider.class, new NamespaceGroupProvider(
                () -> registry.find(NamespaceService.class), registry.getSetting(OPEN_DEFAULT_NAMESPACE_OVERSEERS)));
        registry.contribute(GroupProvider.class, new ListedGroupProvider(AccessPrincipal.INSTALLATION_ADMIN,
                registry.getSetting(INSTALLATION_ADMINS), () -> registry.find(NamespaceService.class)));
        registry.contribute(GroupProvider.class, creators(registry));
        registry.contribute(AccessAuditListener.class, new AccessAuditLog());
        // Made on first use, once every plugin has contributed its rules, groups and listeners.
        registry.provideDefault(AccessPolicy.class, () -> new RuleAccessPolicy(registry.all(AccessRule.class),
                registry.all(AccessAuditListener.class)));
        registry.provideDefault(PrincipalResolver.class,
                () -> new GroupPrincipalResolver(registry.all(GroupProvider.class)));
        ScopedAccessGuard.hookInto(registry);
        AccessCheck.install(registry);
    }

    /** The namespace creators as {@link #NAMESPACE_CREATORS} lists them, or every user for {@value #EVERYBODY}. */
    private static GroupProvider creators(PluginRegistry registry) {
        String listed = registry.getSetting(NAMESPACE_CREATORS);
        if (Arrays.stream(listed.split(",")).map(String::strip).anyMatch(EVERYBODY::equals)) {
            return (user, namespace) -> Set.of(AccessPrincipal.NAMESPACE_CREATOR);
        }
        return new ListedGroupProvider(AccessPrincipal.NAMESPACE_CREATOR, listed,
                () -> registry.find(NamespaceService.class));
    }
}
