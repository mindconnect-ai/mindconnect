package ai.mindconnect.agent.plugin.toolregistry;

import java.util.Optional;

/**
 * What a tool reads by key — a base directory, an API key. The keys are the tools' own, an open set;
 * without a source of the host's, a tool finds the installation's settings
 * ({@code tavilyApiKey} is {@code tools.tavily-api-key}).
 */
@FunctionalInterface
public interface ToolSettingSource {

    /** The text set under {@code key}; empty when nothing is. */
    Optional<String> get(String key);
}
