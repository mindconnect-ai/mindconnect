package ai.mindconnect.agent.plugin.toolregistry;

import java.util.Optional;

/**
 * What a tool reads by key — a base directory, an API key — as the host names it. The keys are the
 * tools' own, an open set no plugin declares, which is why they are not settings of the registry.
 * Without one, a tool finds nothing set.
 */
@FunctionalInterface
public interface ToolSettingSource {

    /** The text set under {@code key}; empty when nothing is. */
    Optional<String> get(String key);
}
