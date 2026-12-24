package ai.mindconnect.agent.api.service.notification;

import java.util.List;

/**
 * The caller's open notifications with what a badge shows of them: how many are unread, and whether one asks for
 * something to be done.
 */
public record NotificationListView(List<NotificationView> data, long unreadCount, boolean actionRequired) {
}
