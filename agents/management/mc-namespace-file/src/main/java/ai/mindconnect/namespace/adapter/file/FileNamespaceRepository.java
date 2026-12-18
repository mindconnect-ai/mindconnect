package ai.mindconnect.namespace.adapter.file;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.service.NamespaceJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * {@link NamespaceRepository} on the file system: one JSON document per
 * namespace under {@code <storageDir>/system/namespaces/<id>.json}.
 * Installation-wide — beside the namespaces' own directories, not inside
 * one of them. Kept as JSON documents, so that a grant this version does not
 * know is written back as it was ({@link NamespaceJson}).
 */
public class FileNamespaceRepository implements NamespaceRepository {

    private static final String DIR = "namespaces";

    private final DocumentDirectory<Namespace, ObjectNode> directory;
    private final NamespaceJson json;

    public FileNamespaceRepository(Path storageDir, ObjectMapper objectMapper) {
        FileRepo repo = FileRepo.open(storageDir, FileRepo.SYSTEM_PARTITION);
        this.json = new NamespaceJson(objectMapper);
        this.directory = DocumentDirectory.of(ObjectNode.class)
                .path((Namespace id) -> DIR + "/" + id.value() + ".json")
                .prettyPrint()
                .build(repo, objectMapper);
    }

    @Override
    public Optional<NamespaceDefinition> findById(Namespace id) {
        // The path is built from the id; a file named like another id is not this namespace.
        return directory.findById(id).map(json::read).filter(ns -> ns.id().equals(id));
    }

    @Override
    public List<NamespaceDefinition> findAll() {
        return directory.findAll(DIR).stream()
                .map(json::read)
                .sorted(Comparator.comparing(ns -> ns.id().value()))
                .toList();
    }

    @Override
    public void save(NamespaceDefinition namespace) {
        directory.compute(namespace.id(), stored -> json.write(namespace, stored));
    }

    @Override
    public boolean insert(NamespaceDefinition namespace) {
        return directory.insert(namespace.id(), json.write(namespace, Optional.empty()));
    }

    @Override
    public boolean deleteById(Namespace id) {
        return directory.deleteById(id);
    }
}
