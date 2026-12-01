package ai.mindconnect.user.service;

import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.out.NotificationRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The {@link NotificationService} of this module. */
public class DefaultNotificationService implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final Clock clock;
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    public DefaultNotificationService(NotificationRepository notificationRepository) {
        this(notificationRepository, Clock.systemUTC());
    }

    public DefaultNotificationService(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = Objects.requireNonNull(notificationRepository, "notificationRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells {@code userId} about {@code draft}, unless they have heard it
     * already: an open entry with the same key is left exactly as it is —
     * read or unread, so raising again never turns a read notice back into an
     * unread one — and a dismissed one is not raised again either.
     *
     * @return the entry this call created, empty when the user already had one
     *         for that key. The current entry either way is {@link #withKey}
     */
    public Optional<Notification> raise(UserId userId, Notification.Draft draft) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(draft, "draft");
        synchronized (lockFor(userId)) {
            if (draft.key() != null && withKey(userId, draft.key()).isPresent()) {
                // Open: they have it. Dismissed: they had it and said so.
                return Optional.empty();
            }
            Notification raised = draft.toNotification(userId, clock.instant());
            notificationRepository.save(raised);
            return Optional.of(raised);
        }
    }

    @Override
    public List<Notification> raiseAll(UserId userId, List<Notification.Draft> drafts) {
        if (drafts == null || drafts.isEmpty()) return List.of();
        return drafts.stream().map(draft -> raise(userId, draft)).flatMap(Optional::stream).toList();
    }

    @Override
    public boolean resolve(UserId userId, String key) {
        Objects.requireNonNull(userId, "userId");
        if (key == null) return false;
        synchronized (lockFor(userId)) {
            List<Notification> hits = notificationRepository.findByUser(userId).stream()
                    .filter(n -> key.equals(n.key()))
                    .toList();
            hits.forEach(n -> notificationRepository.deleteById(n.id()));
            return !hits.isEmpty();
        }
    }

    @Override
    public int resolveOthers(UserId userId, String prefix, Collection<String> keep) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(prefix, "prefix");
        Set<String> kept = keep == null ? Set.of() : Set.copyOf(keep);
        synchronized (lockFor(userId)) {
            List<Notification> gone = notificationRepository.findByUser(userId).stream()
                    .filter(n -> n.key() != null && n.key().startsWith(prefix) && !kept.contains(n.key()))
                    .toList();
            gone.forEach(n -> notificationRepository.deleteById(n.id()));
            return gone.size();
        }
    }

    @Override
    public List<Notification> open(UserId userId) {
        return notificationRepository.findByUser(userId).stream()
                .filter(Notification::open)
                .sorted(newestFirst())
                .toList();
    }

    @Override
    public long unreadCount(UserId userId) {
        return notificationRepository.findByUser(userId).stream().filter(Notification::unread).count();
    }

    @Override
    public boolean hasActionRequired(UserId userId) {
        return notificationRepository.findByUser(userId).stream()
                .anyMatch(n -> n.open() && n.level() == NotificationLevel.ACTION_REQUIRED);
    }

    @Override
    public void markAllRead(UserId userId) {
        Instant now = clock.instant();
        synchronized (lockFor(userId)) {
            notificationRepository.findByUser(userId).stream()
                    .filter(Notification::unread)
                    .forEach(n -> notificationRepository.save(n.readAt(now)));
        }
    }

    @Override
    public boolean dismiss(UserId userId, NotificationId id) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            return notificationRepository.findById(id)
                    .filter(n -> n.userId().equals(userId))
                    .map(n -> {
                        notificationRepository.save(n.dismissedAt(clock.instant()));
                        return true;
                    })
                    .orElse(false);
        }
    }

    @Override
    public int dismissAll(UserId userId) {
        Instant now = clock.instant();
        synchronized (lockFor(userId)) {
            List<Notification> open = notificationRepository.findByUser(userId).stream().filter(Notification::open).toList();
            open.forEach(n -> notificationRepository.save(n.dismissedAt(now)));
            return open.size();
        }
    }

    /** The user's entry for {@code key}, open or dismissed; empty when they never had one. */
    public Optional<Notification> withKey(UserId userId, String key) {
        if (key == null) return Optional.empty();
        return notificationRepository.findByUser(userId).stream()
                .filter(n -> key.equals(n.key()))
                .max(Comparator.comparing(Notification::createdAt));
    }

    private static Comparator<Notification> newestFirst() {
        return Comparator.comparing(Notification::createdAt, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private Object lockFor(UserId id) {
        return locks.computeIfAbsent(id, k -> new Object());
    }
}
