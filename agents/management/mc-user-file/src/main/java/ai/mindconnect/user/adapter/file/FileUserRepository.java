package ai.mindconnect.user.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.common.crypto.Sha256;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.out.UserRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link UserRepository} on the file system: one JSON document per user under
 * {@code <storageDir>/system/users/} — installation-wide, beside the namespaces.
 *
 * <p>A user id is whatever the identity provider calls the user — mixed case,
 * {@code @}, dots — so it is not a file name as it stands. The file is named
 * by a readable, lower-cased form of the id plus a short hash of the exact id:
 * {@code Alice} and {@code alice} get two files even on a case-insensitive
 * file system, and the name still tells a human whose file it is.
 */
public class FileUserRepository implements UserRepository {

    private final SystemDocumentDirectory<User> userDirectory;

    public FileUserRepository(Path storageDir, JsonMapperFactory json) {
        Objects.requireNonNull(storageDir, "storageDir");
        this.userDirectory = new SystemDocumentDirectory<>(storageDir, "users", User.class, json);
    }

    @Override
    public Optional<User> findById(UserId id) {
        return userDirectory.findById(fileKey(id)).filter(user -> user.id().equals(id));
    }

    @Override
    public List<User> findAll() {
        return userDirectory.findAll();
    }

    @Override
    public void save(User user) {
        userDirectory.save(fileKey(user.id()), user);
    }

    /** The file name (without {@code .json}) a user id is stored under. */
    static String fileKey(UserId id) {
        String readable = id.value().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        if (readable.length() > 64) {
            readable = readable.substring(0, 64);
        }
        return readable + "-" + Sha256.hex(id.value()).substring(0, 12);
    }
}
