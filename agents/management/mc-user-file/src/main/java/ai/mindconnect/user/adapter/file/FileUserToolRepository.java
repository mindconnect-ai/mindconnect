package ai.mindconnect.user.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.out.UserToolRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link UserToolRepository} on the file system: one JSON document per binding
 * under {@code <storageDir>/system/user-tools/<id>.json} — installation-wide,
 * beside the users, their tokens and their connections.
 */
public class FileUserToolRepository implements UserToolRepository {

    private final SystemDocumentDirectory<UserTool> toolDirectory;

    public FileUserToolRepository(Path storageDir, JsonMapperFactory json) {
        Objects.requireNonNull(storageDir, "storageDir");
        this.toolDirectory = new SystemDocumentDirectory<>(storageDir, "user-tools", UserTool.class, json);
    }

    @Override
    public void save(UserTool tool) {
        toolDirectory.save(tool.id().value(), tool);
    }

    @Override
    public Optional<UserTool> findById(UserToolId id) {
        return toolDirectory.findById(id.value()).filter(tool -> tool.id().equals(id));
    }

    @Override
    public List<UserTool> findByUser(UserId userId) {
        return toolDirectory.findAll().stream().filter(tool -> tool.userId().equals(userId)).toList();
    }

    @Override
    public void deleteById(UserToolId id) {
        toolDirectory.deleteById(id.value());
    }
}
