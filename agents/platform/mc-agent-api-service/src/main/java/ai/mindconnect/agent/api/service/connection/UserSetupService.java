package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Keeps a user's "you have not connected a mailbox yet" notices in step with
 * what they have connected, looked at when they sign in: one notice per thing
 * the installed tools ask to be connected that this user has nothing attached
 * for.
 *
 * <p>One per provider, not per tool: five mail tools share one mailbox, and
 * five notices about the same missing account would be five times the same
 * request. What is no longer missing is cleared, so a user who configures
 * their mailbox does not have to tidy the notice away; and because clearing
 * removes the entry rather than dismissing it, the same gap coming back later
 * — a connection removed — raises a fresh notice instead of staying quiet.
 *
 * <p>Failure is never fatal: an error is logged and the sign-in goes on. A
 * user must be able to sign in to an installation whose mail server is down.
 */
public class UserSetupService {

    public static final String KEY_PREFIX = "setup.connection.";

    private static final Logger log = LoggerFactory.getLogger(UserSetupService.class);

    private final ManagementRuntime runtime;
    private final ToolConnectionService toolConnectionService;
    private final String connectPageHref;

    /**
     * @param connectPageHref where a notice sends the user to connect what is missing, the host's page
     */
    public UserSetupService(ManagementRuntime runtime, ToolConnectionService toolConnectionService,
                            String connectPageHref) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.toolConnectionService = Objects.requireNonNull(toolConnectionService, "toolConnectionService");
        this.connectPageHref = Objects.requireNonNull(connectPageHref, "connectPageHref");
    }

    /**
     * Raises a notice for every provider {@code user} still has to connect and clears the notices for
     * what they connected since; nothing without a notification service.
     *
     * @return how many notices were raised
     */
    public int refreshSetupNotices(UserId user) {
        Objects.requireNonNull(user, "user");
        NotificationService notificationService = notificationService().orElse(null);
        if (notificationService == null) {
            return 0;
        }
        try {
            List<Notification.Draft> pending = missingConnections(user);
            Set<String> keys = pending.stream().map(Notification.Draft::key)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            notificationService.resolveOthers(user, KEY_PREFIX, keys);
            return notificationService.raiseAll(user, pending).size();
        } catch (RuntimeException e) {
            log.warn("Connection setup check failed for {} — skipped", user.value(), e);
            return 0;
        }
    }

    private List<Notification.Draft> missingConnections(UserId user) {
        if (!toolConnectionService.keepsConnections()) {
            return List.of();
        }
        return toolConnectionService.connectionSpecs().stream()
                .filter(spec -> toolConnectionService.connectionsOf(user, spec.provider()).isEmpty())
                .map(this::draft)
                .toList();
    }

    private Notification.Draft draft(ConnectionSpec spec) {
        StringBuilder body = new StringBuilder("The ")
                .append(spec.provider()).append(" tools run on an account of your own, and you have not ")
                .append("attached one yet.");
        if (spec.description() != null && !spec.description().isBlank()) {
            body.append(' ').append(spec.description().strip());
            if (!spec.description().strip().endsWith(".")) body.append('.');
        }
        body.append(" Nobody else can see it, and a password is stored encrypted.");
        return new Notification.Draft(
                KEY_PREFIX + spec.provider(),
                NotificationLevel.ACTION_REQUIRED,
                "Still to connect: " + spec.title(),
                body.toString(),
                "Connect it",
                connectPageHref);
    }

    private Optional<NotificationService> notificationService() {
        return runtime.find(NotificationService.class);
    }
}
