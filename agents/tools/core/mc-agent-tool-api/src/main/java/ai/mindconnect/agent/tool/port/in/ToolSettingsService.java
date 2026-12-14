package ai.mindconnect.agent.tool.port.in;

import java.util.Map;

import ai.mindconnect.agent.tool.domain.ToolSettings;

/**
 * What the namespace decided about its tools — which are off, how they describe themselves, which its users may
 * add to their own chats — for whoever reads or changes those decisions from outside a turn: the admin UI, a
 * program. With the access plugin, every user of the namespace reads them and only whoever may manage the
 * namespace changes them. A turn reads them below this service, from the store, for whoever it runs.
 */
public interface ToolSettingsService {

    /** What was decided for {@code toolName}, or {@link ToolSettings#none()}. */
    ToolSettings getToolSettings(String toolName);

    /** Everything that was decided, by tool name; only tools that deviate appear. */
    Map<String, ToolSettings> getAllToolSettings();

    /**
     * Records the decisions for {@code toolName}, replacing what was decided before; an empty
     * {@link ToolSettings} lets the tool be as its source defines it again.
     *
     * @throws IllegalStateException if the installation stores no tool settings
     */
    void updateToolSettings(String toolName, ToolSettings settings);
}
