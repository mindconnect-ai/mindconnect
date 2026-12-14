package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.user.service.DefaultNotificationService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ConnectionSetupCheckTest {

    private static final UserId ALICE = UserId.of("alice");

    private static final Schema MAILBOX = Schema.object()
            .prop("host", Schema.string().description("Your IMAP server."))
            .prop("password", Schema.string().format(Schema.Format.PASSWORD))
            .require("host", "password");

    private static final ConnectionSpec EMAIL = ConnectionSpec.form("email", "Mailbox", MAILBOX)
            .description("The mailbox the email tools read.")
            .allowingSeveral();

    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository());
    private final NotificationService notifications =
            new DefaultNotificationService(new InMemoryNotificationRepository());

    @Test
    void a_user_with_nothing_attached_is_asked_once_per_provider() {
        setup(EMAIL).refreshSetupNotices(ALICE);

        assertThat(notifications.open(ALICE)).singleElement().satisfies(notice -> {
            assertThat(notice.key()).isEqualTo("setup.connection.email");
            assertThat(notice.title()).contains("Mailbox");
            assertThat(notice.level()).isEqualTo(NotificationLevel.ACTION_REQUIRED);
            assertThat(notice.actionHref()).isEqualTo("/admin/profile");
        });
    }

    @Test
    void the_notice_goes_away_by_itself_once_something_is_attached() {
        UserSetupService setup = setup(EMAIL);
        setup.refreshSetupNotices(ALICE);
        assertThat(notifications.open(ALICE)).hasSize(1);

        service.add(ALICE, "email", "Privat", Map.of("host", "imap.example.com", "password", "s3cret"),
                Set.of("password"));
        setup.refreshSetupNotices(ALICE);

        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void signing_in_again_does_not_pile_notices_up() {
        UserSetupService setup = setup(EMAIL);

        setup.refreshSetupNotices(ALICE);
        assertThat(setup.refreshSetupNotices(ALICE)).isZero();

        assertThat(notifications.open(ALICE)).hasSize(1);
    }

    @Test
    void a_host_that_keeps_no_connections_asks_for_none() {
        // Nowhere to attach one: a notice would be a request nobody can fulfil.
        ToolConnectionService without = new ToolConnectionService(provider(registry(EMAIL)), provider((ConnectionService) null), null);
        UserSetupService setup = new UserSetupService(List.of(new ConnectionSetupCheck(without)),
                provider(notifications));

        assertThat(setup.refreshSetupNotices(ALICE)).isZero();
        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void the_schema_says_which_fields_are_secret() {
        assertThat(ToolConnectionService.secretFields(MAILBOX)).containsExactly("password");
        assertThat(ToolConnectionService.secretFields(null)).isEmpty();
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private UserSetupService setup(ConnectionSpec... specs) {
        ToolConnectionService connections = new ToolConnectionService(provider(registry(specs)), provider(service), null);
        return new UserSetupService(List.of(new ConnectionSetupCheck(connections)), provider(notifications));
    }

    private static ToolRegistry registry(ConnectionSpec... specs) {
        List<ConnectionSpec> declared = List.of(specs);
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) {
                return Optional.empty();
            }
            @Override public List<ConnectionSpec> connectionSpecs() { return declared; }
        };
    }

    /** What a host hands out: {@code value}, empty for null. */
    private static <T> Supplier<Optional<T>> provider(T value) {
        return () -> Optional.ofNullable(value);
    }

}
