package ai.mindconnect.agent.api.service.notification;

import java.time.Instant;

import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;

/**
 * Something the caller is told: its {@code level}, text and, where there is something to do about it, the
 * {@code actionLabel} and the {@code actionHref} to do it at. {@code readAt} is absent until it was read.
 */
public record NotificationView(String id, String key, NotificationLevel level, String title, String body,
                               String actionLabel, String actionHref, Instant createdAt, Instant readAt) {

    static NotificationView of(Notification notification) {
        return new NotificationView(notification.id().value(), notification.key(), notification.level(),
                notification.title(), notification.body(), notification.actionLabel(), notification.actionHref(),
                notification.createdAt(), notification.readAt());
    }
}
