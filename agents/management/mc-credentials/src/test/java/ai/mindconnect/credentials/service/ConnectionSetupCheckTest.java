package ai.mindconnect.credentials.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.service.DefaultNotificationService;

/** What the installed tools ask a user to connect, the notices for what is missing, and testing a connection. */
class ConnectionSetupCheckTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private static final Schema MAILBOX = Schema.object()
            .prop("host", Schema.string().description("Your IMAP server."))
            .prop("password", Schema.string().format(Schema.Format.PASSWORD))
            .require("host", "password");

    private static final ConnectionSpec EMAIL = ConnectionSpec.form("email", "Mailbox", MAILBOX)
            .description("The mailbox the email tools read.")
            .allowingSeveral();

    private final NotificationService notifications =
            new DefaultNotificationService(new InMemoryNotificationRepository());
    private final AtomicReference<ConnectionTester> tester = new AtomicReference<>();
    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
            Clock.systemUTC(), new ConnectionTools(() -> Optional.of(registry()), connection -> connection,
                    () -> Optional.of(notifications)));

    @Test
    void a_user_with_nothing_attached_is_asked_once_per_provider() {
        service.updateSetupNotices(ALICE, "/admin/profile");

        assertThat(notifications.open(ALICE)).singleElement().satisfies(notice -> {
            assertThat(notice.key()).isEqualTo("setup.connection.email");
            assertThat(notice.title()).contains("Mailbox");
            assertThat(notice.level()).isEqualTo(NotificationLevel.ACTION_REQUIRED);
            assertThat(notice.actionHref()).isEqualTo("/admin/profile");
        });
    }

    @Test
    void the_notice_goes_away_by_itself_once_something_is_attached() {
        service.updateSetupNotices(ALICE, "/admin/profile");
        assertThat(notifications.open(ALICE)).hasSize(1);

        mailbox(ALICE);
        service.updateSetupNotices(ALICE, "/admin/profile");

        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void signing_in_again_does_not_pile_notices_up() {
        service.updateSetupNotices(ALICE, "/admin/profile");
        assertThat(service.updateSetupNotices(ALICE, "/admin/profile")).isZero();

        assertThat(notifications.open(ALICE)).hasSize(1);
    }

    @Test
    void without_notices_or_tools_nothing_is_asked_for() {
        ConnectionService bare = new DefaultConnectionService(new InMemoryConnectionRepository());

        assertThat(bare.updateSetupNotices(ALICE, "/admin/profile")).isZero();
        assertThat(bare.getConnectionSpecs()).isEmpty();
        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void the_specs_come_from_the_installed_tools() {
        assertThat(service.getConnectionSpecs()).containsExactly(EMAIL);
        assertThat(service.findConnectionSpec("email")).contains(EMAIL);
        assertThat(service.findConnectionSpec("ftp")).isEmpty();
    }

    @Test
    void a_failed_test_marks_the_connection_and_a_passed_one_puts_it_back_in_service() {
        Connection stored = mailbox(ALICE);
        tester.set(connection -> ConnectionTest.failed("The password was refused."));

        assertThat(service.test(ALICE, stored.id())).map(ConnectionTest::ok).contains(false);
        Connection refused = service.find(ALICE, stored.id()).orElseThrow();
        assertThat(refused.state()).isEqualTo(ConnectionState.ERROR);
        assertThat(refused.stateDetail()).isEqualTo("The password was refused.");

        tester.set(connection -> ConnectionTest.ok("Signed in."));
        assertThat(service.test(ALICE, stored.id())).map(ConnectionTest::ok).contains(true);
        assertThat(service.find(ALICE, stored.id()).orElseThrow().state()).isEqualTo(ConnectionState.CONNECTED);
    }

    @Test
    void a_tester_that_throws_is_a_failed_test() {
        Connection stored = mailbox(ALICE);
        tester.set(connection -> {
            throw new IllegalStateException("no route");
        });

        assertThat(service.test(ALICE, stored.id())).hasValueSatisfying(test -> {
            assertThat(test.ok()).isFalse();
            assertThat(test.message()).contains("no route");
        });
    }

    @Test
    void another_users_connection_and_a_provider_without_a_test_are_not_tested() {
        Connection stored = mailbox(ALICE);

        assertThat(service.test(ALICE, stored.id())).isEmpty();
        tester.set(connection -> ConnectionTest.ok("Signed in."));
        assertThat(service.test(BOB, stored.id())).isEmpty();
        assertThat(service.findConnectionTester("email")).isPresent();
    }

    @Test
    void the_schema_says_which_fields_are_secret() {
        assertThat(ConnectionService.secretFields(MAILBOX)).containsExactly("password");
        assertThat(ConnectionService.secretFields(null)).isEmpty();
    }

    private Connection mailbox(UserId user) {
        return service.add(user, "email", "Privat", Map.of("host", "imap.example.com", "password", "s3cret"),
                Set.of("password"));
    }

    private ToolRegistry registry() {
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) {
                return Optional.empty();
            }
            @Override public List<ConnectionSpec> connectionSpecs() { return List.of(EMAIL); }
            @Override public Optional<ConnectionTester> connectionTesterOf(String provider) {
                return "email".equals(provider) ? Optional.ofNullable(tester.get()) : Optional.empty();
            }
        };
    }
}
