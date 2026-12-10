package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.common.Versions;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The templateDirectory a namespace saved, one JSON file each under {@code vector-stores/templateDirectory}. */
public final class FileVectorStoreTemplateRepository implements VectorStoreTemplateRepository {

    private final JsonDirectory<VectorStoreTemplate> templateDirectory;

    FileVectorStoreTemplateRepository(JsonDirectory<VectorStoreTemplate> templateDirectory) {
        this.templateDirectory = templateDirectory;
    }

    @Override
    public List<VectorStoreTemplate> findAll() {
        return templateDirectory.findAll();
    }

    @Override
    public Optional<VectorStoreTemplate> findById(String name) {
        return templateDirectory.findById(name);
    }

    @Override
    public VectorStoreTemplate save(VectorStoreTemplate template) {
        Path file = templateDirectory.fileOf(template.name());
        return JsonDirectory.locked(file, () -> {
            Long stored = templateDirectory.read(file).flatMap(VectorStoreTemplate::version).orElse(null);
            VectorStoreTemplate saved = template.withVersion(Versions.next(stored, template.version().orElse(null),
                    "VectorStoreTemplate", template.name()));
            templateDirectory.write(file, saved);
            return saved;
        });
    }

    @Override
    public void deleteById(String name) {
        templateDirectory.deleteById(name);
    }
}
