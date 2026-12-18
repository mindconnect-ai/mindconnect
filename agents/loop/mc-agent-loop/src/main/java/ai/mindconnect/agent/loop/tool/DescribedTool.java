package ai.mindconnect.agent.loop.tool;

import java.util.LinkedHashMap;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * A tool wearing the description an operator gave it.
 *
 * <p>{@link #execute} is untouched: an override that changed behaviour would be
 * a different tool, not a better label. Parameter descriptions are replaced
 * one property at a time; types, {@code required} and enums stay as the source
 * reported them, because edited ones build calls the server rejects.
 */
public final class DescribedTool implements Tool {

    private final Tool delegate;
    private final String description;
    private final Map<String, String> parameterDescriptions;

    private DescribedTool(Tool delegate, String description, Map<String, String> parameterDescriptions) {
        this.delegate = delegate;
        this.description = description;
        this.parameterDescriptions = parameterDescriptions;
    }

    /**
     * Wraps {@code delegate} when the operator's {@code description} or {@code parameterDescriptions}
     * actually say something about its text; returns it unchanged otherwise, so a tool nobody
     * touched carries no wrapper at all.
     *
     * @param description {@code null} or blank leaves the tool's own
     */
    public static Tool wrap(Tool delegate, String description, Map<String, String> parameterDescriptions) {
        if (delegate == null) {
            return delegate;
        }
        boolean hasDescription = description != null && !description.isBlank();
        if (!hasDescription && parameterDescriptions.isEmpty()) {
            return delegate;
        }
        return new DescribedTool(delegate, hasDescription ? description : null, parameterDescriptions);
    }

    /**
     * Wraps {@code delegate} with a single replacement description; returns
     * it unchanged when there is none. This is the agent-level override —
     * what an agent definition says about a tool it binds.
     */
    public static Tool withDescription(Tool delegate, String description) {
        if (delegate == null || description == null || description.isBlank()) {
            return delegate;
        }
        return new DescribedTool(delegate, description, Map.of());
    }

    @Override
    public ToolDefinition definition() {
        ToolDefinition underlying = delegate.definition();
        return new ToolDefinition(underlying.name(),
                description != null ? description : underlying.description(),
                parametersSchema(underlying.parametersSchema()));
    }

    private Map<String, Object> parametersSchema(Map<String, Object> schema) {
        if (parameterDescriptions.isEmpty()) {
            return schema;
        }
        Object properties = schema.get("properties");
        if (!(properties instanceof Map<?, ?> propertyMap)) {
            return schema;                       // nothing shaped like parameters
        }
        Map<String, Object> patchedProperties = new LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<?, ?> property : propertyMap.entrySet()) {
            String parameter = String.valueOf(property.getKey());
            Object definition = property.getValue();
            String replacement = parameterDescriptions.get(parameter);
            if (replacement != null && !replacement.isBlank() && definition instanceof Map<?, ?> fields) {
                Map<String, Object> patched = new LinkedHashMap<>();
                fields.forEach((key, value) -> patched.put(String.valueOf(key), value));
                patched.put("description", replacement);
                patchedProperties.put(parameter, patched);
                changed = true;
            } else {
                patchedProperties.put(parameter, definition);
            }
        }
        if (!changed) {
            return schema;
        }
        Map<String, Object> patchedSchema = new LinkedHashMap<>(schema);
        patchedSchema.put("properties", patchedProperties);
        return patchedSchema;
    }

    @Override
    public boolean needsApproval() {
        return delegate.needsApproval();
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return delegate.execute(call);
    }
}
