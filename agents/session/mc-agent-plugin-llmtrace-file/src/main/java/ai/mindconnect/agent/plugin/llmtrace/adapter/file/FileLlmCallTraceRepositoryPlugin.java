package ai.mindconnect.agent.plugin.llmtrace.adapter.file;

import java.util.List;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.plugin.llmtrace.LlmCallTracePlugin;
import ai.mindconnect.plugin.setting.Setting;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** The traces of the LLM calls on files under the data directory, a folder per namespace. */
public final class FileLlmCallTraceRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "llm-traces";

    @Override
    public String name() {
        return "trace-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY, LlmCallTracePlugin.MAX_PER_SESSION);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(LlmCallTraceRepository.class, () -> new FileLlmCallTraceRepository(registry.getSetting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.getSetting(LlmCallTracePlugin.MAX_PER_SESSION), registry.get(ScopeSupplier.class)));
    }
}
