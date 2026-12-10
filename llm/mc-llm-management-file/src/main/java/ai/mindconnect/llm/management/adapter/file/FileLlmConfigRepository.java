package ai.mindconnect.llm.management.adapter.file;

import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.common.Versions;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Stores LLM configs under {@code {base}/{namespace}/system/llm-configs/{id}.json}.
 *
 * <p>{@link #save} checks the version a config carries against the stored one and
 * stores it one higher, both under the file's write lock.
 */
public class FileLlmConfigRepository implements LlmConfigRepository {

    private static final String DIR = "system/llm-configs";

    private final DocumentDirectory<LlmConfigId, LlmConfig> configDirectory;

    public FileLlmConfigRepository(Path storageDir, ObjectMapper objectMapper, TenantScope scope) {
        this.configDirectory = DocumentDirectory.of(LlmConfig.class)
                .path((LlmConfigId id) -> DIR + "/" + id.value() + ".json")
                .build(() -> FileRepo.open(storageDir, scope.tenant().namespace()), objectMapper);
    }

    @Override
    public void save(LlmConfig config) {
        configDirectory.compute(config.id(), current -> config.withVersion(Versions.next(
                current.map(LlmConfig::version).orElse(null), config.version(),
                "LlmConfig", config.id().value())));
    }

    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        // The directory is flat: a file of another tenant with the same value is not this config.
        return configDirectory.findById(id).filter(config -> config.id().equals(id));
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return findAll().stream().filter(c -> c.name().equals(name)).findFirst();
    }

    @Override
    public List<LlmConfig> findAll() {
        return configDirectory.findAll(DIR).stream().sorted(LlmConfig.BY_NAME).toList();
    }

    @Override
    public void deleteById(LlmConfigId id) {
        configDirectory.deleteById(id);
    }
}
