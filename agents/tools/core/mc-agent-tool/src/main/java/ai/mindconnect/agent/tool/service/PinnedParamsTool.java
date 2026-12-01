package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fixes {@link ToolBinding#fixedParameters()}: written over the model's
 * arguments before the tool executes and removed from the schema the model
 * sees — it cannot set what it is never offered.
 */
public final class PinnedParamsTool implements Tool {

    /** {@link ToolBinding#FIXED_PARAMETERS}. */
    public static final String OVERRIDE_KEY = ToolBinding.FIXED_PARAMETERS;

    private final Tool delegate;
    private final Map<String, Object> pinned;

    private PinnedParamsTool(Tool delegate, Map<String, Object> pinned) {
        this.delegate = delegate;
        this.pinned = pinned;
    }

    /** Wraps {@code delegate} when the binding fixes parameters; identity otherwise. */
    public static Tool wrap(ToolBinding binding, Tool delegate) {
        if (binding == null || delegate == null) {
            return delegate;
        }
        Map<String, Object> pinned = binding.fixedParameters();
        return pinned.isEmpty() ? delegate : new PinnedParamsTool(delegate, pinned);
    }

    @Override
    public ToolDefinition definition() {
        ToolDefinition underlying = delegate.definition();
        return new ToolDefinition(underlying.name(), underlying.description(),
                parametersSchema(underlying.parametersSchema()));
    }

    private Map<String, Object> parametersSchema(Map<String, Object> underlying) {
        Map<String, Object> schema = new LinkedHashMap<>(underlying);
        if (schema.get("properties") instanceof Map<?, ?> properties) {
            Map<String, Object> visible = new LinkedHashMap<>();
            properties.forEach((k, v) -> {
                if (!pinned.containsKey(String.valueOf(k))) {
                    visible.put(String.valueOf(k), v);
                }
            });
            schema.put("properties", visible);
        }
        if (schema.get("required") instanceof List<?> required) {
            schema.put("required", required.stream()
                    .map(String::valueOf)
                    .filter(name -> !pinned.containsKey(name))
                    .toList());
        }
        return schema;
    }

    @Override
    public boolean needsApproval() {
        return delegate.needsApproval();
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        Map<String, Object> merged = new LinkedHashMap<>(call.arguments());
        merged.putAll(pinned);
        return delegate.execute(new ToolCall(call.callId(), call.toolName(), merged));
    }
}
