package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.component.NotificationsComponent;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.port.in.NotificationService;

import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The notification panel behind the header's bell. Everything here acts on
 * the caller's own notices: an id that is not theirs is answered like one that
 * does not exist.
 *
 * <p>Opening the panel marks what is in it as read — that is what opening it
 * means — so the bell loses its count in the same patch that shows the list.
 * Dismissing keeps the entry but takes it off the list; see
 * {@link ai.mindconnect.user.domain.Notification}.
 *
 * <p>The service is looked up per call: a host may define it after this one.
 * Without it the panel is not found.
 */
@UiEndpoint(name = "Notification", value = NotificationsComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class NotificationUiService {

    private final Supplier<Optional<NotificationService>> notifications;
    private final Clock clock = Clock.systemUTC();

    public NotificationUiService(Supplier<Optional<NotificationService>> notifications) {
        this.notifications = notifications;
    }

    /** @throws DomainException NOT_FOUND on a host without notifications */
    private NotificationService notifications() {
        return notifications.get().orElseThrow(() -> DomainException.notFound("Notifications", "panel"));
    }

    @UiGet
    public UiPatch open(@UiValue UserId id) {
        var list = notifications().open(id);
        notifications().markAllRead(id);
        UiDialog dialog = UiDialog.of("Notifications", null,
                NotificationsComponent.body(list, clock.instant()));
        dialog.setId(NotificationsComponent.DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(NotificationsComponent.DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog))
                .patch(UiPatch.Operation.replace(NotificationsComponent.BADGE_ID, badge(id)));
    }

    @UiPost("/close")
    public UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(NotificationsComponent.DIALOG_ID));
    }

    @UiPost("/{id}/dismiss")
    public UiPatch dismiss(String id, @UiValue UserId me) {
        boolean dismissed = notifications().dismiss(me, NotificationId.of(id));
        UiPatch patch = redraw(me);
        return dismissed ? patch
                : patch.toast(UiToast.info("That notification is already gone.").title("Nothing to dismiss"));
    }

    @UiPost("/dismiss-all")
    public UiPatch dismissAll(@UiValue UserId me) {
        int count = notifications().dismissAll(me);
        return redraw(me).toast(count == 0
                ? UiToast.info("There was nothing on the list.").title("Nothing to dismiss")
                : UiToast.success(count == 1 ? "One notification dismissed."
                        : count + " notifications dismissed.").title("List cleared"));
    }

    /**
     * A notice cleared because its condition went away disappears on the next
     * sign-in, so this redraw is only ever about what the user just did.
     */
    private UiPatch redraw(UserId user) {
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(NotificationsComponent.BODY_ID,
                        NotificationsComponent.body(notifications().open(user), clock.instant())))
                .patch(UiPatch.Operation.replace(NotificationsComponent.BADGE_ID, badge(user)));
    }

    private UiNode badge(UserId user) {
        return NotificationsComponent.badge(notifications().unreadCount(user), notifications().hasActionRequired(user));
    }
}
