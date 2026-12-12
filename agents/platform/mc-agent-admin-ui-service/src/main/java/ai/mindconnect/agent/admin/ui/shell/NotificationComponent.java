package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The notification bell in the header and its panel. Shaped like
 * {@link TaskMonitorComponent}: fixed ids, replaced in place. Rendered per page,
 * not streamed, because it changes only when the user acts.
 */
public final class NotificationComponent {

    public static final String BADGE_ID = "notifications-badge";
    public static final String DIALOG_ID = "notifications-dialog";
    public static final String BODY_ID = "notifications-body";

    public static final String API = "/admin/api/notifications";

    private NotificationComponent() { }

    /**
     * The count is a sibling of the button, for the reason
     * {@link TaskMonitorComponent#badge} gives.
     *
     * @param actionRequired whether one of them is waiting for the user to do something
     */
    public static UiStack badge(long unread, boolean actionRequired) {
        UiAction open = UiAction.link(BADGE_ID + "-link", "Notifications").icon("bell")
                .appearance(UiAction.Appearance.ICON)
                .dispatch("GET", API);
        UiStack badge = UiStack.of(BADGE_ID).direction(UiStack.Direction.HORIZONTAL).gap(4).child(open);
        if (unread > 0) {
            badge.child(count(unread));
        }
        badge.setOnClick(UiTrigger.api("GET", API));
        badge.setTitle(unread == 0
                ? "Notifications — nothing new"
                : unread + (unread == 1 ? " notification" : " notifications") + " you have not read");
        badge.withCssClass("notifications-badge"
                + (unread > 0 ? " is-unread" : "")
                + (actionRequired ? " is-action-required" : ""));
        return badge;
    }

    private static UiText count(long unread) {
        UiText text = UiText.of(BADGE_ID + "-count", unread > 99 ? "99+" : String.valueOf(unread));
        text.withCssClass("notifications-count");
        return text;
    }

    /** Every notice still on the user's list, newest first. */
    public static UiStack body(List<Notification> notifications, Instant now) {
        UiStack body = UiStack.of(BODY_ID).gap(12);
        if (notifications.isEmpty()) {
            UiText empty = UiText.of(BODY_ID + "-empty", "Nothing waiting. Notices about your setup show up here.");
            empty.withCssClass("sui-hint");
            body.child(empty);
        } else {
            for (Notification notification : notifications) {
                body.child(entry(notification, now));
            }
        }
        UiStack actionStack = UiStack.of(BODY_ID + "-actions").direction(UiStack.Direction.HORIZONTAL).gap(8);
        if (!notifications.isEmpty()) {
            actionStack.child(UiAction.secondary(BODY_ID + "-dismiss-all", "Dismiss all").icon("check")
                    .dispatch("POST", API + "/dismiss-all"));
        }
        actionStack.child(UiAction.secondary(BODY_ID + "-close", "Close").icon("close")
                .onClick(DialogPatch.close(DIALOG_ID)));
        body.child(actionStack);
        return body;
    }

    static UiStack entry(Notification notification, Instant now) {
        String id = "notification-" + notification.id().value();
        UiStack entry = UiStack.of(id).gap(4);
        entry.withCssClass("notification-entry " + levelClass(notification.level())
                + (notification.unread() ? " is-unread" : ""));

        UiText title = UiText.of(id + "-title", notification.title());
        title.withCssClass("notification-title");
        entry.child(title);

        if (notification.body() != null && !notification.body().isBlank()) {
            UiText text = UiText.of(id + "-body", notification.body());
            text.withCssClass("notification-body");
            entry.child(text);
        }

        UiText when = UiText.of(id + "-when", ago(notification.createdAt(), now));
        when.withCssClass("sui-hint notification-when");
        entry.child(when);

        UiStack actionStack = UiStack.of(id + "-actions").direction(UiStack.Direction.HORIZONTAL).gap(8);
        if (notification.hasAction()) {
            actionStack.child(UiLink.of(id + "-go", notification.actionHref(), notification.actionLabel()));
        }
        actionStack.child(UiAction.secondary(id + "-dismiss", "Dismiss").icon("close")
                .appearance(UiAction.Appearance.ICON)
                .dispatch("POST", API + "/" + notification.id().value() + "/dismiss"));
        entry.child(actionStack);
        return entry;
    }

    private static String levelClass(NotificationLevel level) {
        return switch (level) {
            case ACTION_REQUIRED -> "is-action-required";
            case WARNING -> "is-warning";
            case INFO -> "is-info";
        };
    }

    /** "just now", "3 hours ago" — the time itself is never what the reader wants here. */
    static String ago(Instant at, Instant now) {
        if (at == null || now == null) return "";
        Duration since = Duration.between(at, now);
        if (since.isNegative() || since.toMinutes() < 1) return "just now";
        if (since.toHours() < 1) return plural(since.toMinutes(), "minute") + " ago";
        if (since.toDays() < 1) return plural(since.toHours(), "hour") + " ago";
        return plural(since.toDays(), "day") + " ago";
    }

    private static String plural(long amount, String unit) {
        return amount + " " + unit + (amount == 1 ? "" : "s");
    }
}
