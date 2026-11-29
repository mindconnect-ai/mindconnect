package ai.mindconnect.llm.builder;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.adapter.file.FileLlmRepositoryFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;

/**
 * The file store, in a class of their own so that the builder touches the optional modules it
 * needs only when it calls here, after asking whether they are there. The mapper knows the
 * time module, as the mapper of every host that keeps these files does.
 */
final class FileLlmStoreFactory {

    private FileLlmStoreFactory() {
    }

    static LlmRepositoryFactory create(Path directory, LlmScopeSupplier scope) {
        return new FileLlmRepositoryFactory(directory,
                new JsonMapperFactory(List.of(new JavaTimeModule(), new LlmJsonModule())).create(), scope);
    }
}
