package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.scope.Namespace;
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
        registry.start();
        return new SessionFileUiService(new SessionOwnership(registry),
                new CurrentCaller(() -> Optional.of(caller::get), true, "nobody"), UserHome.none(), Optional::empty);
    }
}
