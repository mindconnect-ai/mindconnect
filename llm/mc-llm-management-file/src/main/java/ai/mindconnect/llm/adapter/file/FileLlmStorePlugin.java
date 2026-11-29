package ai.mindconnect.llm.adapter.file;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The LLM configurations and prices on files under the data directory, a folder per namespace of the
 * registry's {@link LlmScopeSupplier}, written with the registry's mapper.
 */
public final class FileLlmStorePlugin implements Plugin {

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "llm-store-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmRepositoryFactory.class, () -> new FileLlmRepositoryFactory(
                registry.setting(DATA_DIRECTORY), registry.get(ObjectMapper.class), registry.get(LlmScopeSupplier.class)));
    }
}
