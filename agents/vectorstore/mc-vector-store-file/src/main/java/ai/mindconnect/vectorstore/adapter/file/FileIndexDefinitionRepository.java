package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;

import java.util.List;
import java.util.Optional;

/** The index definitions a namespace saved, one JSON file each under {@code vector-stores/indexDirectory}. */
public final class FileIndexDefinitionRepository implements IndexDefinitionRepository {

    private final JsonDirectory<IndexDefinition> indexDirectory;

    FileIndexDefinitionRepository(JsonDirectory<IndexDefinition> indexDirectory) {
        this.indexDirectory = indexDirectory;
    }

    @Override
    public List<IndexDefinition> findAll() {
        return indexDirectory.findAll();
    }

    @Override
    public Optional<IndexDefinition> findById(String name) {
        return indexDirectory.findById(name);
    }

    @Override
    public void save(IndexDefinition index) {
        indexDirectory.save(index.name(), index);
    }

    @Override
    public void deleteById(String name) {
        indexDirectory.deleteById(name);
    }
}
