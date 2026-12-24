package ai.mindconnect.agent.api.service.notification;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * The caller's own notifications: listed, marked read and dismissed. Reading the list does not mark anything
 * read, so a client that only shows a badge leaves them unread.
 */
public final class NotificationApiService {

    private final ManagementRuntime runtime;

    public NotificationApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public NotificationListView getNotifications() {
        UserId caller = runtime.scope().user();
        NotificationService notificationService = notificationService();
        return new NotificationListView(
                notificationService.open(caller).stream().map(NotificationView::of).toList(),
                notificationService.unreadCount(caller), notificationService.hasActionRequired(caller));
    }

    public NotificationListView markAllRead() {
        notificationService().markAllRead(runtime.scope().user());
        return getNotifications();
    }

    public void dismiss(String notificationId) {
        if (!notificationService().dismiss(runtime.scope().user(), NotificationId.of(notificationId))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                    "No such notification: " + notificationId);
        }
    }

    /** Dismisses every open notification of the caller, and answers how many there were. */
    public int dismissAll() {
        return notificationService().dismissAll(runtime.scope().user());
    }

    private NotificationService notificationService() {
        return runtime.find(NotificationService.class).orElseThrow(() -> new NotConfiguredException("Notifications"));
    }
}
