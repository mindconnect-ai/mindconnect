package ai.mindconnect.agent.api.service.tool;

import java.util.Map;

import ai.mindconnect.agent.tool.domain.ToolSettings;

/**
 * What a namespace changed about a tool, read and written in one shape: {@code enabled} false switches the tool
 * off, {@code description} and {@code parameterDescriptions} replace what the tool says about itself,
 * {@code usersMayAdd} decides whether users may add it to their own chats. A null leaves the tool's default.
 */
public record ToolSettingsView(Boolean enabled, String description, Map<String, String> parameterDescriptions,
                               Boolean usersMayAdd) {

    static ToolSettingsView of(ToolSettings settings) {
        return new ToolSettingsView(settings.enabled(), settings.description(), settings.parameterDescriptions(),
                settings.usersMayAdd());
    }

    ToolSettings toSettings() {
        return new ToolSettings(enabled, description == null || description.isBlank() ? null : description.strip(),
                parameterDescriptions, usersMayAdd);
    }
}
