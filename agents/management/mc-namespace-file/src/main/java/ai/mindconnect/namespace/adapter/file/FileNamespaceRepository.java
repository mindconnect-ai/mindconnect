package ai.mindconnect.namespace.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * {@link NamespaceRepository} on the file system: one JSON document per
 * namespace under {@code <storageDir>/system/namespaces/<id>.json}.
 * Installation-wide — beside the namespaces' own directories, not inside
 * one of them.
 */
public class FileNamespaceRepository implements NamespaceRepository {

    private static final String DIR = "namespaces";

    private final DocumentDirectory<Namespace, NamespaceDefinition> directory;

    public FileNamespaceRepository(Path storageDir, ObjectMapper objectMapper) {
        FileRepo repo = FileRepo.open(storageDir, FileRepo.SYSTEM_PARTITION);
        this.directory = DocumentDirectory.of(NamespaceDefinition.class)
                .path((Namespace id) -> DIR + "/" + id.value() + ".json")
                .prettyPrint()
                .build(repo, objectMapper);
    }

    @Override
    public Optional<NamespaceDefinition> findById(Namespace id) {
        // The path is built from the id; a file named like another id is not this namespace.
        return directory.findById(id).filter(ns -> ns.id().equals(id));
    }

    @Override
    public List<NamespaceDefinition> findAll() {
        return directory.findAll(DIR).stream()
                .sorted(Comparator.comparing(ns -> ns.id().value()))
                .toList();
    }

    @Override
    public void save(NamespaceDefinition namespace) {
        directory.save(namespace.id(), namespace);
    }

    @Override
    public boolean insert(NamespaceDefinition namespace) {
        return directory.insert(namespace.id(), namespace);
    }

    @Override
    public boolean deleteById(Namespace id) {
        return directory.deleteById(id);
    }
}
