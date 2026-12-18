package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.service.StoredDefinition;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The store definitions of a namespace, one JSON file each under {@code vector-stores/instanceDirectory}, in the
 * shape of {@link StoredDefinition}. Deleting one deletes its member list too.
 */
public final class FileVectorStoreDefinitionRepository implements VectorStoreDefinitionRepository {

    private final JsonDirectory<StoredDefinition> instanceDirectory;
    private final JsonDirectory<?> memberDirectory;

    FileVectorStoreDefinitionRepository(JsonDirectory<StoredDefinition> instanceDirectory, JsonDirectory<?> memberDirectory) {
        this.instanceDirectory = instanceDirectory;
        this.memberDirectory = memberDirectory;
    }

    @Override
    public List<VectorStoreDefinition> findAll() {
        return instanceDirectory.findAll().stream().map(StoredDefinition::toDefinition).toList();
    }

    @Override
    public Optional<VectorStoreDefinition> findById(String name) {
        return instanceDirectory.findById(name).map(StoredDefinition::toDefinition);
    }

    @Override
    public void save(VectorStoreDefinition definition) {
        instanceDirectory.save(definition.name(), StoredDefinition.from(definition));
    }

    @Override
    public VectorStoreDefinition saveIfAbsent(VectorStoreDefinition definition) {
        Path file = instanceDirectory.fileOf(definition.name());
        return JsonDirectory.locked(file, () -> {
            Optional<StoredDefinition> existing = instanceDirectory.read(file);
            if (existing.isPresent()) {
                return existing.get().toDefinition();
            }
            instanceDirectory.write(file, StoredDefinition.from(definition));
            return definition;
        });
    }

    @Override
    public void deleteById(String name) {
        instanceDirectory.deleteById(name);
        memberDirectory.deleteById(name);
    }
}
