package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Alice's session {@value #SESSION}, whose working directory holds {@code out/result.csv} and {@code page.html},
 * and the Files dialog's service over it.
 */
public final class SessionFileFixture {

    public static final String SESSION = "s1";

    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    private SessionFileFixture() {
    }

    /** The working directory, made under {@code tmp}. */
    public static String directory(Path tmp) throws Exception {
        Path work = Files.createDirectories(tmp.resolve("work")).toRealPath();
        Files.createDirectories(work.resolve("out"));
        Files.writeString(work.resolve("out/result.csv"), "total\n60\n");
        Files.writeString(work.resolve("page.html"), "<script>alert(1)</script>");
        return work.toString();
    }

    /** The service, with the session working in {@code root}, for whoever {@code caller} names. */
    public static SessionFileUiService service(String root, Supplier<Optional<UserId>> caller) {
        ScopeSupplier scope = ScopeSupplier.withHome(new Namespace("test"));
        var sessions = new InMemorySessionRepository(scope);
        var messages = new InMemorySessionMessageRepository(scope, Clock.systemUTC());
        SessionManagement management = new RepositorySessionManagement(sessions,
                new DefaultSessionStore(sessions, messages), new InMemoryAgentRepository(scope),
                SessionDirectoryPolicy.unrestricted(), LifecycleWithoutRuntime.over(sessions), ScopeSupplier.local());
        new DefaultSessionStore(sessions, messages).insert(new Session(SessionId.of(SESSION), UserId.of("alice"),
                Optional.empty(), HELPER, Map.of(Session.WORKING_DIRECTORY, root),
                Instant.parse("2026-11-01T00:00:00Z")));
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> management);
        registry.provide(AccessGuard.class, SessionFileFixture::ownerWrites);
        registry.provide(ScopeSupplier.class, () -> () -> Scope.of(new Namespace("test"), caller.get().orElse(null)));
        registry.start();
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        return new SessionFileUiService(new SessionOwnership(runtime), UserHome.none(), runtime);
    }

    /** As the access plugin answers for a session: its owner writes it, nobody else. */
    private static AccessGuard ownerWrites() {
        return new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return what instanceof AccessResource.Session session && user != null && user.equals(session.owner());
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
