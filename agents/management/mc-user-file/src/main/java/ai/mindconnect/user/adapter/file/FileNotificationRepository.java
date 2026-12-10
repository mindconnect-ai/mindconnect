package ai.mindconnect.user.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationId;
import ai.mindconnect.user.port.out.NotificationRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link NotificationRepository} on the file system: one JSON document per
 * notification under {@code <storageDir>/system/notifications/<id>.json} —
 * installation-wide, beside the users and their tokens. A lookup by user reads
 * the directory: a person carries a handful of open notices, not millions.
 */
public class FileNotificationRepository implements NotificationRepository {

    private final SystemDocumentDirectory<Notification> notificationDirectory;

    public FileNotificationRepository(Path storageDir, JsonMapperFactory json) {
        Objects.requireNonNull(storageDir, "storageDir");
        this.notificationDirectory = new SystemDocumentDirectory<>(storageDir, "notifications", Notification.class, json);
    }

    @Override
    public void save(Notification notification) {
        notificationDirectory.save(notification.id().value(), notification);
    }

    @Override
    public Optional<Notification> findById(NotificationId id) {
        return notificationDirectory.findById(id.value()).filter(n -> n.id().equals(id));
    }

    @Override
    public List<Notification> findByUser(UserId userId) {
        return notificationDirectory.findAll().stream().filter(n -> n.userId().equals(userId)).toList();
    }

    @Override
    public void deleteById(NotificationId id) {
        notificationDirectory.deleteById(id.value());
    }
}
