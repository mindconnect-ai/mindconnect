package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.service.DefaultNotificationService;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a user finds when they sign in: what a check reports is waiting as a
 * notice, and what it has stopped reporting is gone.
 */
class UserSetupServiceTest {

    private static final UserId ALICE = UserId.of("alice");

    private final NotificationService notifications =
            new DefaultNotificationService(new InMemoryNotificationRepository());

    @Test
    void every_missing_thing_a_check_reports_becomes_one_notice() {
        Missing check = new Missing("mail-host", "mail-password");

        setup(check).refreshSetupNotices(ALICE);

        assertThat(notifications.open(ALICE))
                .extracting(Notification::key)
                .containsExactlyInAnyOrder("setup.test.mail-host", "setup.test.mail-password");
    }

    @Test
    void the_notice_goes_away_by_itself_once_the_check_stops_reporting_it() {
        Missing check = new Missing("mail-host");
        UserSetupService setup = setup(check);
        setup.refreshSetupNotices(ALICE);
        assertThat(notifications.open(ALICE)).hasSize(1);

        check.missing.clear();
        setup.refreshSetupNotices(ALICE);

        assertThat(notifications.open(ALICE)).isEmpty();
    }

    @Test
    void signing_in_again_with_the_same_gap_does_not_pile_up_notices() {
        UserSetupService setup = setup(new Missing("mail-host"));

        setup.refreshSetupNotices(ALICE);
        int raisedAgain = setup.refreshSetupNotices(ALICE);

        assertThat(raisedAgain).isZero();
        assertThat(notifications.open(ALICE)).hasSize(1);
    }

    @Test
    void a_check_that_throws_does_not_keep_anybody_from_signing_in() {
        UserSetupService setup = new UserSetupService(List.of(new Exploding()), provider(notifications));

        assertThat(setup.refreshSetupNotices(ALICE)).isZero();
    }

    @Test
    void a_host_without_notifications_does_the_checks_no_harm() {
        UserSetupService setup = new UserSetupService(List.<SetupCheck>of(new Missing("mail-host")),
                provider((NotificationService) null));

        assertThat(setup.refreshSetupNotices(ALICE)).isZero();
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private UserSetupService setup(SetupCheck check) {
        return new UserSetupService(List.of(check), provider(notifications));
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

    /** What a host hands out: {@code value}, empty for null. */
    private static <T> Supplier<Optional<T>> provider(T value) {
        return () -> Optional.ofNullable(value);
    }

}
