package ai.mindconnect.agent.loop.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the model reads about a tool it may call: its name, what it is for and
 * the JSON schema of its arguments. The loop's own type, so that a tool can be
 * described without knowing which model gateway will offer it.
 */
public record ToolDefinition(String name, String description, Map<String, Object> parametersSchema) {

    public ToolDefinition {
        parametersSchema = Collections.unmodifiableMap(new LinkedHashMap<>(parametersSchema));
    }
}
