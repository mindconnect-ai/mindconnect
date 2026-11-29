package ai.mindconnect.agent.trace.adapter;

import java.util.List;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;

import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The traces of the LLM calls on files under the data directory, a folder per namespace. */
public final class FileLlmCallTraceRepositoryPlugin implements Plugin {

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
        registry.provide(LlmCallTraceRepository.class, () -> new FileLlmCallTraceRepository(registry.setting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.setting(LlmCallTracePlugin.MAX_PER_SESSION), registry.get(ScopeSupplier.class)));
        // A session's traces go with it.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(LlmCallTraceRepository.class).deleteBySession(session.id()));
    }
}
