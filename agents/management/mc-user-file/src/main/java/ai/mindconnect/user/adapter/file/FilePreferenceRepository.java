package ai.mindconnect.user.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.domain.Preferences;
import ai.mindconnect.user.port.out.PreferenceRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link PreferenceRepository} on the file system: one JSON document per user
 * and scope under {@code <storageDir>/system/preferences/<user>/<scope>.json}
 * — installation-wide, beside the users. The user's directory is named the way
 * {@link FileUserRepository} names the user's file; the scope is safe as a file
 * name because {@link Preferences#SCOPE} allows nothing else.
 */
public class FilePreferenceRepository implements PreferenceRepository {

    private final SystemDocumentDirectory<Preferences> preferenceDirectory;

    public FilePreferenceRepository(Path storageDir, JsonMapperFactory json) {
        Objects.requireNonNull(storageDir, "storageDir");
        this.preferenceDirectory = new SystemDocumentDirectory<>(storageDir, "preferences", Preferences.class, json);
    }

    @Override
    public Optional<Preferences> findByUserIdAndScope(UserId userId, String scope) {
        return preferenceDirectory.findById(key(userId, checked(scope)))
                .filter(p -> p.userId().equals(userId) && p.scope().equals(scope));
    }

    @Override
    public List<Preferences> findByUser(UserId userId) {
        return preferenceDirectory.findAll(FileUserRepository.fileKey(userId)).stream()
                .filter(p -> p.userId().equals(userId)).toList();
    }

    @Override
    public void save(Preferences preferences) {
        preferenceDirectory.save(key(preferences.userId(), checked(preferences.scope())), preferences);
    }

    @Override
    public void deleteByUserIdAndScope(UserId userId, String scope) {
        preferenceDirectory.deleteById(key(userId, checked(scope)));
    }

    private static String key(UserId userId, String scope) {
        return FileUserRepository.fileKey(userId) + "/" + scope;
    }

    /** A scope becomes a file name: nothing but what {@link Preferences#SCOPE} allows gets that far. */
    private static String checked(String scope) {
        if (scope == null || !Preferences.SCOPE.matcher(scope).matches()) {
            throw new IllegalArgumentException("Not a preference scope: " + scope);
        }
        return scope;
    }
}
