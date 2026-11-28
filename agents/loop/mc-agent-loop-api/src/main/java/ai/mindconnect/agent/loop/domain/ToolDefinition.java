package ai.mindconnect.agent.loop.domain;

import ai.mindconnect.schema.Schema;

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

    /**
     * A definition whose arguments are stated as a {@link Schema} — {@code Schema.object().prop("zone",
     * Schema.string()).require("zone")} — instead of the JSON schema written out as maps. What is kept
     * is the same map either way, so stored and sent definitions do not change.
     */
    public static ToolDefinition of(String name, String description, Schema parameter) {
        return new ToolDefinition(name, description, parameter.toMap());
    }
}
