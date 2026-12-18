package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The store lists what the scope may read, in its own query; what the runtime does for the whole namespace
 * runs as the system and still sees every session, whichever user's call set it off.
 */
@Timeout(60)
class ListsInTheStoreTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final UserId CAROL = UserId.of("carol");

    @TempDir
    Path data;

    private final AtomicReference<PluginRegistry> registry = new AtomicReference<>();

    private LocalManagementRuntime runtime(Plugin... plugins) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("Answered.")).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("registry-of-the-test", registry::set));
        for (Plugin plugin : plugins) {
            builder.plugin(plugin);
        }
        return builder.build();
    }

    /** The store's own list, asked in {@code scope}. */
    private List<SessionId> listedIn(Scope scope) {
        ThreadBoundScopeSupplier bound = (ThreadBoundScopeSupplier) registry.get().get(ScopeSupplier.class);
        return bound.runIn(scope, () -> registry.get().get(SessionRepository.class).findAll()).stream()
                .map(Session::id).toList();
    }

    private static SessionId open(LocalManagementRuntime runtime, UserId user) {
        return runtime.in(Scope.of(ACME, user)).sessionManagement().createSession(SessionSpec.of(user, ASSISTANT)).id();
    }

    @Test
    void a_users_list_query_returns_their_own_rows_from_the_store_itself_and_an_overseers_every_row() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            SessionId annas = open(runtime, ANNA);
            SessionId bens = open(runtime, BEN);

            assertThat(listedIn(Scope.of(ACME, ANNA))).containsExactly(annas);
            assertThat(listedIn(Scope.of(ACME, BEN))).containsExactly(bens);
            assertThat(listedIn(Scope.of(ACME, CAROL))).as("the admin oversees").containsExactlyInAnyOrder(annas, bens);
            assertThat(listedIn(Scope.system(ACME))).as("the system").containsExactlyInAnyOrder(annas, bens);
            assertThat(listedIn(Scope.of(ACME))).as("nobody").isEmpty();
        }
    }

    @Test
    void a_session_its_user_deletes_takes_every_session_under_it_along_even_one_they_may_not_read() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            SessionId annas = open(runtime, ANNA);
            // Under anna's session, one of the system's: a job's, which anna does not see.
            SessionId systems = runtime.in(Scope.system(ACME)).sessionManagement()
                    .createSession(SessionSpec.of(null, ASSISTANT).childOf(annas)).id();
            assertThat(listedIn(Scope.of(ACME, ANNA))).doesNotContain(systems);

            runtime.in(Scope.of(ACME, ANNA)).sessionManagement().delete(annas);

            assertThat(listedIn(Scope.system(ACME))).doesNotContain(annas, systems);
        }
    }

    @Test
    void a_migration_a_users_request_sets_off_sees_every_session_of_the_namespace() {
        SessionId annas;
        SessionId bens;
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            annas = open(runtime, ANNA);
            bens = open(runtime, BEN);
        }
        List<SessionId> seen = new CopyOnWriteArrayList<>();
        Plugin counting = Plugin.of("counting-migration", into -> into.contribute(Migration.class, new Migration() {
            @Override
            public String id() {
                return "count-sessions";
            }

            @Override
            public String version() {
                return "99.0.0";
            }

            @Override
            public String migrate() {
                into.get(SessionRepository.class).findAll().forEach(session -> seen.add(session.id()));
                return "counted";
            }
        }));

        try (LocalManagementRuntime runtime = runtime(counting)) {
            // anna's call is the first in acme since the start: the migration runs before it.
            runtime.in(Scope.of(ACME, ANNA)).sessionManagement().getSessions();
        }

        assertThat(seen).containsExactlyInAnyOrder(annas, bens);
    }
}
