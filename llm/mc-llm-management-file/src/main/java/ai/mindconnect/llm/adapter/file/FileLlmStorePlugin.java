package ai.mindconnect.llm.adapter.file;

import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The LLM configurations and prices on files under the data directory, written with the registry's mapper. */
public final class FileLlmStorePlugin implements Plugin {

    private final Path dataDir;
    private final LlmScopeSupplier scope;

    public FileLlmStorePlugin(Path dataDir, LlmScopeSupplier scope) {
        this.dataDir = dataDir;
        this.scope = scope;
    }

    @Override
    public String name() {
        return "llm-store-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmRepositoryFactory.class,
                () -> new FileLlmRepositoryFactory(dataDir, registry.get(ObjectMapper.class), scope));
    }
}
