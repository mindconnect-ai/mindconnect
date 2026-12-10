package ai.mindconnect.llm.adapter.file;

import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.domain.LlmPriceList;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Stores LLM price periods under {@code {base}/{namespace}/system/llm-prices/{id}.json},
 * next to the configs they price — one small file per period.
 */
public class FileLlmPriceRepository implements LlmPriceRepository {

    private static final String DIR = "system/llm-prices";

    private final DocumentDirectory<LlmPriceId, LlmPrice> priceDirectory;

    public FileLlmPriceRepository(Path storageDir, ObjectMapper objectMapper, LlmScopeSupplier scope) {
        this.priceDirectory = DocumentDirectory.of(LlmPrice.class)
                .path((LlmPriceId id) -> DIR + "/" + id.value() + ".json")
                .build(() -> FileRepo.open(storageDir, scope.namespace()), objectMapper);
    }

    @Override
    public void save(LlmPrice price) {
        priceDirectory.save(price.id(), price);
    }

    @Override
    public Optional<LlmPrice> findById(LlmPriceId id) {
        return priceDirectory.findById(id).filter(price -> price.id().equals(id));
    }

    @Override
    public List<LlmPrice> findByConfigName(String configName) {
        return findAll().stream().filter(p -> p.configName().equals(configName)).toList();
    }

    @Override
    public List<LlmPrice> findAll() {
        return priceDirectory.findAll(DIR).stream().sorted(LlmPriceList.CHRONOLOGICAL).toList();
    }

    @Override
    public void deleteById(LlmPriceId id) {
        priceDirectory.deleteById(id);
    }
}
