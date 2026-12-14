package ai.mindconnect.namespace.access.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The plugin's policy and principals are defaults: a plugin's rule at the default order is asked before
 * the installation's own, its group provider adds to the others, and a policy it provides replaces the
 * default one.
 */
class AccessPluginTest {

    private static final Scope SAM = Scope.of(new Namespace("acme"), UserId.of("sam"));
    private static final AccessResource.Session ANNAS = AccessResource.Session.of(SessionId.of("s-1"), UserId.of("anna"));

    private static PluginRegistry registry(Plugin... plugins) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new AccessPlugin());
        for (Plugin plugin : plugins) {
            registry.install(plugin);
        }
        registry.start();
        return registry;
    }

    private static boolean allows(PluginRegistry registry, Scope scope, AccessAction action, AccessResource what) {
        AccessPrincipal who = registry.get(PrincipalResolver.class).principalOf(scope);
        return registry.get(AccessPolicy.class).allows(who, action, what);
    }

    @Test
    void a_rule_and_a_group_a_plugin_contributes_grant_what_the_default_rules_do_not() {
        PluginRegistry registry = registry(Plugin.of("support", into -> {
            into.contribute(GroupProvider.class, (user, namespace) -> Set.of("support"));
            into.contribute(AccessRule.class, (who, action, what) -> who.inGroup("support") && action == AccessAction.READ
                    ? AccessVote.ALLOW : AccessVote.ABSTAIN);
        }));

        assertThat(allows(registry, SAM, AccessAction.READ, ANNAS)).isTrue();
        assertThat(allows(registry, SAM, AccessAction.WRITE, ANNAS)).isFalse();
    }

    @Test
    void a_rule_at_the_default_order_may_refuse_what_the_default_rules_grant() {
        PluginRegistry registry = registry(Plugin.of("read-only", into -> into.contribute(AccessRule.class,
                (who, action, what) -> action == AccessAction.DELETE ? AccessVote.DENY : AccessVote.ABSTAIN)));

        assertThat(allows(registry, Scope.of(new Namespace("acme"), UserId.of("anna")), AccessAction.DELETE, ANNAS)).isFalse();
        assertThat(allows(registry, Scope.of(new Namespace("acme"), UserId.of("anna")), AccessAction.WRITE, ANNAS)).isTrue();
    }

    @Test
    void a_policy_a_plugin_provides_replaces_the_default_one() {
        PluginRegistry registry = registry(Plugin.of("open", into ->
                into.provide(AccessPolicy.class, () -> (who, action, what) -> true)));

        assertThat(allows(registry, SAM, AccessAction.DELETE, ANNAS)).isTrue();
    }

    @Test
    void the_installation_admins_setting_names_them() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(AccessPlugin.INSTALLATION_ADMINS, "sam");
        registry.install(new AccessPlugin());
        registry.start();

        assertThat(registry.get(PrincipalResolver.class).principalOf(SAM).groups())
                .contains(AccessPrincipal.INSTALLATION_ADMIN);
    }

    private static boolean mayCreateANamespace(String creators, Scope scope) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(AccessPlugin.NAMESPACE_CREATORS, creators);
        registry.set(AccessPlugin.INSTALLATION_ADMINS, "ida");
        registry.install(new AccessPlugin());
        registry.start();
        return allows(registry, scope, AccessAction.MANAGE, AccessResource.Namespace.toBeCreated());
    }

    @Test
    void only_the_listed_creators_and_the_installation_admins_create_a_namespace_and_a_star_lets_everybody() {
        Scope ida = Scope.of(Namespace.DEFAULT, UserId.of("ida"));
        Scope anna = Scope.of(Namespace.DEFAULT, UserId.of("anna"));

        assertThat(mayCreateANamespace("", SAM)).as("unset: nobody").isFalse();
        assertThat(mayCreateANamespace("", ida)).as("the installation's admin").isTrue();
        assertThat(mayCreateANamespace("sam", SAM)).isTrue();
        assertThat(mayCreateANamespace("sam", anna)).isFalse();
        assertThat(mayCreateANamespace(" * ", anna)).isTrue();
        assertThat(mayCreateANamespace("*", Scope.system(Namespace.DEFAULT))).as("the system").isTrue();
        assertThat(mayCreateANamespace("*", Scope.of(Namespace.DEFAULT))).as("nobody").isFalse();
    }

    @Test
    void a_creator_manages_no_namespace_they_are_not_admin_of() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(AccessPlugin.NAMESPACE_CREATORS, "*");
        registry.install(new AccessPlugin());
        registry.start();

        assertThat(allows(registry, SAM, AccessAction.MANAGE, AccessResource.Namespace.of("globex"))).isFalse();
    }
}
