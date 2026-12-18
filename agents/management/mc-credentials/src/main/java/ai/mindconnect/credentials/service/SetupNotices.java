package ai.mindconnect.credentials.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;

/**
 * A user's "still to connect" notices: one per provider, not per tool, since five mail tools share one
 * mailbox. What is no longer missing is resolved rather than dismissed, so the same gap coming back later
 * raises a fresh notice.
 */
final class SetupNotices {

    static final String KEY_PREFIX = "setup.connection.";

    private SetupNotices() {
    }

    /** Raises the notices for {@code missing} and resolves the others; how many were raised. */
    static int update(NotificationService notificationService, UserId userId, List<ConnectionSpec> missing,
                      String connectHref) {
        List<Notification.Draft> pending = missing.stream().map(spec -> draft(spec, connectHref)).toList();
        Set<String> keys = pending.stream().map(Notification.Draft::key).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        notificationService.resolveOthers(userId, KEY_PREFIX, keys);
        return notificationService.raiseAll(userId, pending).size();
    }

    private static Notification.Draft draft(ConnectionSpec spec, String connectHref) {
        StringBuilder body = new StringBuilder("The ")
                .append(spec.provider()).append(" tools run on an account of your own, and you have not ")
                .append("attached one yet.");
        if (spec.description() != null && !spec.description().isBlank()) {
            body.append(' ').append(spec.description().strip());
            if (!spec.description().strip().endsWith(".")) body.append('.');
        }
        body.append(" Nobody else can see it, and a password is stored encrypted.");
        return new Notification.Draft(KEY_PREFIX + spec.provider(), NotificationLevel.ACTION_REQUIRED,
                "Still to connect: " + spec.title(), body.toString(), "Connect it", connectHref);
    }
}
