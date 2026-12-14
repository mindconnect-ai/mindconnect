package ai.mindconnect.agent.tool.service;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.port.out.ToolRepository;

/**
 * The namespace's tool settings as its {@link ToolRepository} keeps them. An installation without one decides
 * nothing: every tool is as its source defines it, and a change is refused.
 */
public final class DefaultToolSettingsService implements ToolSettingsService {

    private final Supplier<Optional<ToolRepository>> toolRepository;

    public DefaultToolSettingsService(Supplier<Optional<ToolRepository>> toolRepository) {
        this.toolRepository = toolRepository;
    }

    @Override
    public ToolSettings getToolSettings(String toolName) {
        return toolRepository.get().map(repository -> repository.getSettings(toolName)).orElseGet(ToolSettings::none);
    }

    @Override
    public Map<String, ToolSettings> getAllToolSettings() {
        return toolRepository.get().map(ToolRepository::getAllSettings).orElse(Map.of());
    }

    @Override
    public void updateToolSettings(String toolName, ToolSettings settings) {
        ToolRepository repository = toolRepository.get()
                .orElseThrow(() -> new IllegalStateException("This installation stores no tool settings"));
        if (settings == null || settings.isEmpty()) {
            repository.delete(toolName);
        } else {
            repository.save(toolName, settings);
        }
    }
}
