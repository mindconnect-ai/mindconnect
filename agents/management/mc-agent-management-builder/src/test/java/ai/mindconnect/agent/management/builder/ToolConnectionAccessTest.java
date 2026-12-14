package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * A user's connections and what they may add to their own tools, on a built runtime: Anna tests her own
 * connection, Ben, another user, finds nothing of hers under his name, and the system tests hers for her; the
 * "still to connect" notices are each user's own; the catalogue offers what the namespace's tool settings let
 * users add, so a namespace manager taking a tool off takes it out of the catalogue.
 */
class ToolConnectionAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ANNA = UserId.of("anna@acme.example");
    private static final UserId BEN = UserId.of("ben@acme.example");
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    private static final ConnectionSpec EMAIL = ConnectionSpec.form("email", "Mailbox",
            Schema.object().prop("host", Schema.string()));

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private ConnectionService connections;
    private UserToolCatalogue catalogue;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .plugin(new CredentialsPlugin(), Plugin.of("mailbox",
                        registry -> registry.contribute(ToolFactory.class, mailRead())))
                .build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : new UserId[] {ANNA, BEN}) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        connections = runtime.get(ConnectionService.class);
        catalogue = runtime.get(UserToolCatalogue.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void a_user_tests_their_own_connection_another_user_finds_nothing_of_it() throws Exception {
        Connection annas = as(AS_ANNA, () -> connections.add(ANNA, "email", "Privat", Map.of("host", "imap"),
                Set.of()));

        assertThat(as(AS_ANNA, () -> connections.test(ANNA, annas.id()))).map(ConnectionTest::ok).contains(true);
        assertThat(as(AS_BEN, () -> connections.test(BEN, annas.id()))).isEmpty();
        assertThat(as(AS_BEN, () -> connections.find(BEN, annas.id()))).isEmpty();
        assertThat(as(AS_BEN, () -> connections.getConnections(BEN, "email"))).isEmpty();
        assertThat(as(AS_SYSTEM, () -> connections.test(ANNA, annas.id()))).map(ConnectionTest::ok).contains(true);
        assertThat(as(AS_ANNA, () -> connections.findConnectionSpec("email"))).contains(EMAIL);
    }

    @Test
    void another_users_connections_are_reached_only_by_the_namespace_manager_and_the_system() throws Exception {
        Connection annas = as(AS_ANNA, () -> connections.add(ANNA, "email", "Privat", Map.of("host", "imap"),
                Set.of()));

        assertThat(as(AS_ANNA, () -> connections.getConnections(ANNA, "email"))).containsExactly(annas);
        assertThat(as(AS_ANNA, () -> connections.rename(ANNA, annas.id(), "Mail"))).isPresent();
        for (Scope refused : new Scope[] {AS_BEN, AS_NOBODY}) {
            for (Callable<?> call : java.util.List.<Callable<?>>of(() -> connections.getConnections(ANNA, "email"),
                    () -> connections.find(ANNA, annas.id()), () -> connections.test(ANNA, annas.id()),
                    () -> connections.add(ANNA, "email", "Fremd", Map.of("host", "imap"), Set.of()),
                    () -> connections.remove(ANNA, annas.id()), () -> {
                        connections.markUnusable(annas.id(), ConnectionState.ERROR, "refused");
                        return null;
                    })) {
                assertThatThrownBy(() -> as(refused, call)).as(refused.toString())
                        .isInstanceOf(AccessDeniedException.class);
            }
        }
        assertThat(as(AS_CAROL, () -> connections.getConnections(ANNA, "email"))).hasSize(1);
        assertThat(as(AS_SYSTEM, () -> connections.find(ANNA, annas.id()))).isPresent();
        as(AS_SYSTEM, () -> {
            connections.markUnusable(annas.id(), ConnectionState.ERROR, "expired");
            return null;
        });
        assertThat(as(AS_ANNA, () -> connections.find(ANNA, annas.id()))).map(Connection::state)
                .contains(ConnectionState.ERROR);
        assertThat(as(AS_BEN, () -> connections.findConnectionSpec("email"))).contains(EMAIL);
    }

    @Test
    void the_tools_reach_a_users_connection_whoever_the_work_runs_for() throws Exception {
        Connection annas = as(AS_ANNA, () -> connections.add(ANNA, "email", "Privat", Map.of("host", "imap"),
                Set.of()));

        assertThat(as(AS_NOBODY, () -> runtime.get(ConnectionResolver.class).resolve(ANNA, "email", null)))
                .map(ToolConnection::key).contains(annas.key());
    }

    @Test
    void the_setup_notices_are_each_users_own() throws Exception {
        as(AS_ANNA, () -> connections.add(ANNA, "email", "Privat", Map.of("host", "imap"), Set.of()));

        assertThat(as(AS_ANNA, () -> connections.updateSetupNotices(ANNA, "/profile"))).isZero();
        assertThat(as(AS_BEN, () -> connections.updateSetupNotices(BEN, "/profile"))).isEqualTo(1);

        NotificationService notices = runtime.get(NotificationService.class);
        assertThat(notices.open(ANNA)).isEmpty();
        assertThat(notices.open(BEN)).singleElement()
                .satisfies(notice -> assertThat(notice.key()).isEqualTo("setup.connection.email"));
    }

    @Test
    void the_catalogue_offers_what_the_namespace_lets_users_add() throws Exception {
        assertThat(as(AS_ANNA, () -> catalogue.contains("mail_read"))).isTrue();
        assertThat(as(AS_ANNA, () -> catalogue.contains("run_agent"))).isFalse();
        assertThat(as(AS_ANNA, () -> catalogue.findConnectionSpec("mail_read"))).contains(EMAIL);

        as(AS_CAROL, () -> {
            runtime.get(ToolSettingsService.class).updateToolSettings("mail_read", ToolSettings.none().withUsersMayAdd(false));
            return null;
        });

        assertThat(as(AS_ANNA, () -> catalogue.contains("mail_read"))).isFalse();
        assertThat(as(AS_BEN, () -> catalogue.getTools().values().stream()
                .anyMatch(names -> names.contains("mail_read")))).isFalse();
    }

    private static ToolFactory mailRead() {
        return new ToolFactory() {
            @Override public String name() { return "mail_read"; }
            @Override public Optional<ConnectionSpec> connectionSpec() { return Optional.of(EMAIL); }
            @Override public Optional<ConnectionTester> connectionTester() {
                return Optional.of(connection -> ConnectionTest.ok("Signed in."));
            }
            @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
                return Tool.of("mail_read", "Reads mail.", Schema.object(), arguments -> "no mail");
            }
        };
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
