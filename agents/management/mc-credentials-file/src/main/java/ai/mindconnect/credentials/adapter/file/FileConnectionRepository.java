package ai.mindconnect.credentials.adapter.file;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * {@link ConnectionRepository} on the file system: one JSON document per
 * connection under {@code <storageDir>/system/connections/<id>.json} —
 * installation-wide, beside the users and their tokens, because an account
 * follows the person and not the namespace they happen to work in.
 *
 * <p>A lookup by user reads the directory: a person attaches a handful of
 * accounts, not millions.
 */
public class FileConnectionRepository implements ConnectionRepository {

    private static final String DIR = "connections";

    private final DocumentDirectory<ConnectionId, Connection> directory;

    public FileConnectionRepository(Path storageDir, ObjectMapper objectMapper) {
        FileRepo repo = FileRepo.open(storageDir, FileRepo.SYSTEM_PARTITION);
        this.directory = DocumentDirectory.of(Connection.class)
                .path((ConnectionId id) -> DIR + "/" + id.value() + ".json")
                .prettyPrint()
                .build(repo, objectMapper);
    }

    @Override
    public void save(Connection connection) {
        directory.save(connection.id(), connection);
    }

    @Override
    public Optional<Connection> findById(ConnectionId id) {
        // The path is built from the id; a file named like another id is not this connection.
        return directory.findById(id).filter(c -> c.id().equals(id));
    }

    @Override
    public List<Connection> findByUser(UserId userId) {
        return directory.findAll(DIR).stream().filter(c -> c.userId().equals(userId)).toList();
    }

    @Override
    public void deleteById(ConnectionId id) {
        directory.deleteById(id);
    }
}
