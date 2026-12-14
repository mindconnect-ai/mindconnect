package ai.mindconnect.agent.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The REST and admin UI ask the runtime's access policy where the registry has one: a rule a plugin
 * contributes counts for them as for the runtime, and so does the installation's setting for admins.
 * A request without a caller reaches nothing, though a principal without a user is the system.
 */
class SessionAccessPolicyTest {

    private static final Namespace TEAM = new Namespace("team");
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId SAM = UserId.of("sam");
    private static final SessionId ALICES = SessionId.of("s-alice");

    /** sam is in support, and support reads every session. */
    private static final Plugin SUPPORT = Plugin.of("support", registry -> {
        registry.contribute(GroupProvider.class, (user, namespace) -> user.equals(SAM) ? Set.of("support") : Set.of());
        registry.contribute(AccessRule.class, (who, action, what) ->
                who.inGroup("support") && action == AccessAction.READ && what instanceof AccessResource.Session
                        ? AccessVote.ALLOW : AccessVote.ABSTAIN);
    });

    private static SessionAccess sessionAccess(boolean adminWritesForeignSessions) {
        ScopeSupplier scope = ScopeSupplier.withHome(TEAM);
        var sessions = new InMemorySessionRepository(scope);
        var messages = new InMemorySessionMessageRepository(scope, Clock.systemUTC());
        SessionManagement management = new RepositorySessionManagement(sessions, new DefaultSessionStore(sessions, messages),
                new InMemoryAgentRepository(scope), SessionDirectoryPolicy.unrestricted(),
                        LifecycleWithoutRuntime.over(sessions), ScopeSupplier.local());
        new DefaultSessionStore(sessions, messages).insert(new Session(ALICES, ALICE, Optional.empty(),
                AgentDefinition.of("helper", "any").withDescription("Helps.").withInstructions("You help."),
                Map.of(), Instant.parse("2026-11-01T00:00:00Z")));
        NamespaceService namespaceService = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        namespaceService.create(TEAM.value(), "Team", CAROL);

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(AccessPlugin.ADMIN_WRITES_FOREIGN_SESSIONS, adminWritesForeignSessions);
        registry.install(new AccessPlugin());
        registry.install(SUPPORT);
        registry.provide(SessionManagement.class, () -> management);
        registry.provide(NamespaceService.class, () -> namespaceService);
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.start();
        return new SessionAccess(registry, new CallerAccess(registry));
    }

    @Test
    void a_rule_a_plugin_contributes_lets_support_read_a_session_and_not_chat_in_it() {
        SessionAccess access = sessionAccess(false);

        assertThat(access.openForInspecting(ALICES, SAM)).isPresent();
        assertThat(access.openForWriting(ALICES, SAM)).isEmpty();
        assertThat(access.openForInspecting(ALICES, BOB)).isEmpty();
    }

    @Test
    void the_admin_reads_another_users_session_and_works_in_it_only_where_the_installation_lets_admins_write() {
        assertThat(sessionAccess(false).openForInspecting(ALICES, CAROL)).isPresent();
        assertThat(sessionAccess(false).openForWriting(ALICES, CAROL)).isEmpty();
        assertThat(sessionAccess(true).openForWriting(ALICES, CAROL)).isPresent();
        assertThat(sessionAccess(true).openForWriting(ALICES, ALICE)).isPresent();
    }

    @Test
    void a_request_without_a_caller_reaches_no_session() {
        SessionAccess access = sessionAccess(true);

        assertThat(access.openForInspecting(ALICES, null)).isEmpty();
        assertThat(access.openForWriting(ALICES, null)).isEmpty();
    }
}
