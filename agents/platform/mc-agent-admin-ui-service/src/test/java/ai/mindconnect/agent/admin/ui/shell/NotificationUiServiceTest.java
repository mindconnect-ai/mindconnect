package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.service.DefaultNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin shell bell: a user acts on their own notices only; somebody else's answers like a missing one. */
class NotificationUiServiceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final DefaultNotificationService notifications =
            new DefaultNotificationService(new InMemoryNotificationRepository());
    private final NotificationUiService service = new NotificationUiService(
            RegistryRuntime.offering(NotificationService.class, notifications));

    @Test
    void dismissing_somebody_elses_notice_answers_like_a_missing_one_and_leaves_it() throws Exception {
        Notification alices = notifications.raise(ALICE, new Notification.Draft("setup.mail", NotificationLevel.INFO,
                "Mail", "Set it up.", "Set it up", "/admin/profile")).orElseThrow();

        String foreign = json(service.dismiss(alices.id().value(), BOB));

        assertThat(foreign).isEqualTo(json(service.dismiss(NotificationId.random().value(), BOB)))
                .contains("already gone");
        assertThat(notifications.open(ALICE)).hasSize(1);
    }

    @Test
    void opening_the_panel_marks_what_is_in_it_as_read() {
        notifications.raise(ALICE, new Notification.Draft("setup.mail", NotificationLevel.INFO,
                "Mail", "Set it up.", "Set it up", "/admin/profile"));

        service.dialog(ALICE);

        assertThat(notifications.unreadCount(ALICE)).isZero();
    }

    private static String json(Object body) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(body);
    }
}
