package ai.mindconnect.agent.api.service.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import org.junit.jupiter.api.Test;

/**
 * A caller's accounts over the API: added from a provider's form and changed without a secret ever coming back,
 * and a provider that is only signed in to cannot be added here.
 */
class ConnectionApiServiceTest {

    private static final Schema MAILBOX = Schema.object()
            .prop("host", Schema.string())
            .prop("password", Schema.string().format(Schema.Format.PASSWORD))
            .require("host", "password");
    private static final ConnectionSpec EMAIL = ConnectionSpec.form("email", "Mailbox", MAILBOX).allowingSeveral();
    private static final ConnectionSpec GRAPH = new ConnectionSpec("microsoft", "Microsoft", null, null,
            List.of(Acquisition.OAuth.of("ms-graph", "Mail.Read")), null, false);

    private final ConnectionTester refusing = connection -> ConnectionTest.failed("Wrong password");
    private final ToolRegistry tools = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(ToolRequest request) {
            return Optional.empty();
        }

        @Override
        public List<ConnectionSpec> connectionSpecs() {
            return List.of(EMAIL, GRAPH);
        }

        @Override
        public Optional<ConnectionTester> connectionTester(String provider) {
            return "email".equals(provider) ? Optional.of(refusing) : Optional.empty();
        }
    };
    private final ConnectionApiService connections = new ConnectionApiService(RegistryRuntime.over(registry()));

    private PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
                Clock.systemUTC(), new ConnectionTools(() -> Optional.of(tools), connection -> connection, Optional::empty));
        registry.provide(ConnectionService.class, () -> service);
        registry.provide(ScopeSupplier.class, () -> () -> Scope.of(new Namespace("acme"), UserId.of("alice@acme.example")));
        return registry;
    }

    private static ConnectionEdit mailbox(String label, String host, String password) {
        return new ConnectionEdit("email", label, password == null ? Map.of("host", host)
                : Map.of("host", host, "password", password, "unasked", "dropped"));
    }

    @Test
    void theProvidersSayHowAnAccountIsMade() {
        List<ConnectionProviderView> providers = connections.getProviders();

        assertThat(providers).extracting(ConnectionProviderView::provider).containsExactly("email", "microsoft");
        assertThat(providers.get(0).form()).containsKey("properties");
        assertThat(providers.get(0).signIn()).isFalse();
        assertThat(providers.get(0).testable()).isTrue();
        assertThat(providers.get(0).multiple()).isTrue();
        assertThat(providers.get(1).form()).isNull();
        assertThat(providers.get(1).signIn()).isTrue();
    }

    @Test
    void anAccountIsAddedFromTheFormAndItsSecretNeverComesBack() {
        ConnectionView added = connections.add(mailbox("Work", " imap.example.com ", "s3cret"));

        assertThat(added.provider()).isEqualTo("email");
        assertThat(added.label()).isEqualTo("Work");
        assertThat(added.state()).isEqualTo("connected");
        assertThat(added.signedIn()).isFalse();
        assertThat(added.settings()).containsEntry("host", "imap.example.com").doesNotContainKeys("password", "unasked");
        assertThat(connections.getConnections(null)).extracting(ConnectionView::id).containsExactly(added.id());
        assertThat(connections.getConnections("microsoft")).isEmpty();
    }

    @Test
    void aChangeKeepsASecretThatIsLeftOutAndAMissingValueIsRefused() {
        ConnectionView added = connections.add(mailbox("Work", "imap.example.com", "s3cret"));

        ConnectionView changed = connections.update(added.id(), mailbox("Home", "imap.example.org", null));

        assertThat(changed.label()).isEqualTo("Home");
        assertThat(changed.settings()).containsEntry("host", "imap.example.org");
        assertThatThrownBy(() -> connections.update(added.id(), new ConnectionEdit(null, "Home", Map.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("host");
        assertThatThrownBy(() -> connections.add(mailbox("Other", "imap.example.com", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("password");
    }

    @Test
    void aProviderThatIsSignedInToOrThatNoToolAsksForCannotBeAddedHere() {
        assertThatThrownBy(() -> connections.add(new ConnectionEdit("microsoft", null, Map.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("signing in");
        assertThatThrownBy(() -> connections.add(new ConnectionEdit("ftp", null, Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> connections.add(new ConnectionEdit(null, null, Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAccountIsTestedMadeTheDefaultAndRemoved() {
        ConnectionView first = connections.add(mailbox("Work", "imap.example.com", "s3cret"));
        ConnectionView second = connections.add(mailbox("Home", "imap.example.org", "s3cret"));

        ConnectionTestView verdict = connections.test(second.id());
        assertThat(verdict.ok()).isFalse();
        assertThat(verdict.message()).isEqualTo("Wrong password");

        assertThat(connections.makeDefault(second.id()).isDefault()).isTrue();
        assertThat(connections.getConnection(first.id()).isDefault()).isFalse();

        connections.remove(first.id());
        assertThatThrownBy(() -> connections.getConnection(first.id())).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> connections.remove("no-such-id")).isInstanceOf(RequestRefusedException.class);
    }
}
