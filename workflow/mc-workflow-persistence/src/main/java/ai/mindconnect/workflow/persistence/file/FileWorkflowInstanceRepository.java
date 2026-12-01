package ai.mindconnect.workflow.persistence.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Instances as one JSON file each, under {@code <baseDir>/<partition>/workflows/instances/}.
 *
 * <p>Writes go through a temporary file and an atomic rename: a suspended
 * instance is the only record that a run ever happened, and a half-written file
 * would lose it for good.
 */
public class FileWorkflowInstanceRepository implements WorkflowInstanceRepository {

    private final Path dataDir;
    private final Supplier<String> partition;
    private final SnapshotSerializer serializer;

    /**
     * @param baseDir   the data directory; the instances live in
     *                  {@code <baseDir>/<partition>/workflows/instances}
     * @param partition the directory level a call reads and writes, asked on
     *                  every call — one partition never sees the instances of another
     * @param json      the host's mapper factory, so a snapshot's JSON knows the host's modules
     */
    public FileWorkflowInstanceRepository(Path baseDir, Supplier<String> partition, JsonMapperFactory json) {
        this(baseDir, partition, new SnapshotSerializer(json));
    }

    public FileWorkflowInstanceRepository(Path baseDir, Supplier<String> partition, SnapshotSerializer serializer) {
        this.dataDir = baseDir;
        this.partition = partition;
        this.serializer = serializer;
    }

    /**
     * The directory a repository over {@code baseDir} and {@code partition}
     * keeps its snapshot files in — for a reader that must find them without
     * creating it, such as the import into another store.
     */
    public static Path directory(Path baseDir, String partition) {
        return FileWorkflowDataRepository.directory(baseDir, partition).resolve("instances");
    }

    /** A partition is one directory level: a plain, non-blank name. */
    static String checkPartition(String partition) {
        if (partition == null || partition.isBlank() || !partition.matches("[A-Za-z0-9._-]+") || partition.startsWith(".")) {
            throw new IllegalArgumentException("Not a valid partition: '" + partition + "'");
        }
        return partition;
    }

    @Override
    public String save(WorkflowInstanceSnapshot snapshot) {
        if (snapshot.getInstanceId() == null || snapshot.getInstanceId().isBlank()) {
            snapshot.setInstanceId(UUID.randomUUID().toString());
        }
        String json = serializer.toJson(snapshot);
        Path target = fileFor(snapshot.getInstanceId());
        try {
            Path temp = Files.createTempFile(instancesDir(), "snapshot", ".tmp");
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + target, e);
        }
        return snapshot.getInstanceId();
    }

    @Override
    public Optional<WorkflowInstanceSnapshot> findById(String instanceId) {
        Path file = fileFor(instanceId);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(read(file));
    }

    @Override
    public List<WorkflowInstanceSnapshot> findByWorkflow(String workflowName) {
        return findAll().stream()
                .filter(s -> workflowName.equals(s.getWorkflowName()))
                .toList();
    }

    @Override
    public List<WorkflowInstanceSnapshot> findAll() {
        try (Stream<Path> files = Files.list(instancesDir())) {
            List<WorkflowInstanceSnapshot> all = new ArrayList<>(files
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .map(this::read)
                    .toList());
            all.sort(Comparator.comparingLong(WorkflowInstanceSnapshot::getSuspendedAt).reversed());
            return all;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + instancesDir(), e);
        }
    }

    @Override
    public boolean delete(String instanceId) {
        try {
            return Files.deleteIfExists(fileFor(instanceId));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete instance " + instanceId, e);
        }
    }

    private WorkflowInstanceSnapshot read(Path file) {
        try {
            return serializer.fromJson(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    /** Ids are generated here, but a caller could hand one in — keep it a file name. */
    private Path fileFor(String instanceId) {
        String safe = instanceId.replaceAll("[^A-Za-z0-9._-]", "_");
        return instancesDir().resolve(safe + ".json");
    }

    /** The instances directory of the partition the current call works in, created on first use. */
    private Path instancesDir() {
        Path dir = directory(dataDir, partition.get());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create " + dir, e);
        }
        return dir;
    }
}
