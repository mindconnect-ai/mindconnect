package ai.mindconnect.agent.admin.ui.shell;

import java.time.Clock;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * Admin shell: the notification panel behind the bell, opening, dismissing and acting on the
 * caller's own notices.
 */
@UiEndpoint(name = "Notification", value = NotificationComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class NotificationUiService {

    private final ManagementRuntime runtime;
    private final Clock clock = Clock.systemUTC();

    public NotificationUiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    private NotificationService notificationsOrNotFound() {
        return notificationService().orElseThrow(() -> DomainException.notFound("Notifications", "panel"));
    }

    @UiGet
    public UiPatch dialog(@UiValue UserId id) {
        var list = notificationsOrNotFound().open(id);
        notificationsOrNotFound().markAllRead(id);
        return DialogPatch.open(NotificationComponent.DIALOG_ID, "Notifications",
                        NotificationComponent.body(list, clock.instant()))
                .patch(UiPatch.Operation.replace(NotificationComponent.BADGE_ID, badge(id)));
    }

    @UiPost("/{id}/dismiss")
    public UiPatch dismiss(String id, @UiValue UserId me) {
        boolean dismissed = notificationsOrNotFound().dismiss(me, NotificationId.of(id));
        UiPatch patch = redraw(me);
        return dismissed ? patch
                : patch.toast(UiToast.info("That notification is already gone.").title("Nothing to dismiss"));
    }

    @UiPost("/dismiss-all")
    public UiPatch dismissAll(@UiValue UserId me) {
        int count = notificationsOrNotFound().dismissAll(me);
        return redraw(me).toast(count == 0
                ? UiToast.info("There was nothing on the list.").title("Nothing to dismiss")
                : UiToast.success(count == 1 ? "One notification dismissed."
                        : count + " notifications dismissed.").title("List cleared"));
    }

    private UiPatch redraw(UserId user) {
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(NotificationComponent.BODY_ID,
                        NotificationComponent.body(notificationsOrNotFound().open(user), clock.instant())))
                .patch(UiPatch.Operation.replace(NotificationComponent.BADGE_ID, badge(user)));
    }

    private UiNode badge(UserId user) {
        return NotificationComponent.badge(notificationsOrNotFound().unreadCount(user),
                notificationsOrNotFound().hasActionRequired(user));
    }

    private Optional<NotificationService> notificationService() {
        return runtime.find(NotificationService.class);
    }
}
