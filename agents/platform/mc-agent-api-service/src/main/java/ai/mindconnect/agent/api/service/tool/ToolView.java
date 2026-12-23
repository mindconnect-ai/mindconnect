package ai.mindconnect.agent.api.service.tool;

import java.util.Map;

/**
 * A tool of the catalog as the API answers it: where it is grouped, how it describes itself to a model, the
 * settings a binding may override, whether the namespace offers it and why it cannot run here, if it cannot.
 * {@code description} and {@code parametersSchema} are null for a tool that could not be resolved.
 */
public record ToolView(String name, String group, String subgroup, String description,
                       Map<String, Object> parametersSchema, Map<String, Object> overridesSchema,
                       boolean enabled, String unavailableBecause, String connectionProvider) {
}
