package ai.mindconnect.agent.admin.setup;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.service.DefaultNotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a user finds when they sign in: what a check reports is waiting as a
 * notice, and what it has stopped reporting is gone.
 */
class UserSetupTest {

    private static final UserId ALICE = UserId.of("alice");

    private final NotificationService notifications =
            new DefaultNotificationService(new InMemoryNotificationRepository());

    @Test
    void every_missing_thing_a_check_reports_becomes_one_notice() {
        Missing check = new Missing("mail-host", "mail-password");

        setup(check).run(ALICE);

        assertThat(notifications.open(ALICE))
                .extracting(Notification::key)
                .containsExactlyInAnyOrder("setup.test.mail-host", "setup.test.mail-password");
    }

    @Test
    void the_notice_goes_away_by_itself_once_the_check_stops_reporting_it() {
        Missing check = new Missing("mail-host");
        UserSetup setup = setup(check);
        setup.run(ALICE);
        assertThat(notifications.open(ALICE)).hasSize(1);

        check.missing.clear();
        setup.run(ALICE);

        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void signing_in_again_with_the_same_gap_does_not_pile_up_notices() {
        UserSetup setup = setup(new Missing("mail-host"));

        setup.run(ALICE);
        int raisedAgain = setup.run(ALICE);

        assertThat(raisedAgain).isZero();
        assertThat(notifications.open(ALICE)).hasSize(1);
    }

    @Test
    void a_check_that_throws_does_not_keep_anybody_from_signing_in() {
        UserSetup setup = new UserSetup(provider(List.of(new Exploding())), provider(notifications));

        assertThat(setup.run(ALICE)).isZero();
    }

    @Test
    void a_host_without_notifications_does_the_checks_no_harm() {
        UserSetup setup = new UserSetup(provider(List.<SetupCheck>of(new Missing("mail-host"))),
                provider((NotificationService) null));

        assertThat(setup.run(ALICE)).isZero();
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private UserSetup setup(SetupCheck check) {
        return new UserSetup(provider(List.of(check)), provider(notifications));
    }

    /** Reports one notice per name still in {@link #missing}. */
    private static final class Missing implements SetupCheck {
        final List<String> missing;

        Missing(String... missing) {
            this.missing = new ArrayList<>(List.of(missing));
        }

        @Override public String keyPrefix() { return "setup.test."; }

        @Override public List<Notification.Draft> run(UserId user) {
            return missing.stream()
                    .map(name -> new Notification.Draft(keyPrefix() + name, NotificationLevel.ACTION_REQUIRED,
                            "Still to set up: " + name, "Set up " + name + ".", "Set it up", "/admin/profile"))
                    .toList();
        }
    }

    private static final class Exploding implements SetupCheck {
        @Override public String keyPrefix() { return "setup.exploding."; }
        @Override public List<Notification.Draft> run(UserId user) {
            throw new IllegalStateException("the mail server is down");
        }
    }

    /** The one ObjectProvider method these classes use; Spring supplies the real thing. */
    private static <T> ObjectProvider<T> provider(T value) {
        return new ObjectProvider<>() {
            @Override public T getIfAvailable() { return value; }
        };
    }

    private static <T> ObjectProvider<T> provider(List<T> values) {
        return new ObjectProvider<>() {
            @Override public T getIfAvailable() { return values.isEmpty() ? null : values.get(0); }
            @Override public java.util.stream.Stream<T> orderedStream() { return values.stream(); }
        };
    }
}
