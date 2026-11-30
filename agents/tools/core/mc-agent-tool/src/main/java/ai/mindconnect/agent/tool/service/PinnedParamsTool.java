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
 * Enforces agent-pinned tool parameters. An {@link ToolBinding} override under
 * the {@code params} key is a map of parameter name → value that the agent's
 * configuration dictates: those values are written over whatever the LLM
 * passed <em>before</em> the tool executes, and the pinned parameters are
 * stripped from the schema the LLM sees — it cannot set what it is never
 * offered.
 *
 * <p>Applied centrally by {@link SpiToolRegistry#resolve}, so pinning works
 * uniformly for every tool source (built-in factories and multi-tool
 * providers alike) without the individual tool knowing about it.
 *
 * <p>Example agent-tool override:
 * <pre>{@code
 *   "overrides": { "params": { "language": "python" } }
 * }</pre>
 * makes {@code code_execute} a Python-only tool for that agent: the LLM is
 * not offered a {@code language} parameter, and any value it passed anyway
 * would be replaced.
 */
public final class PinnedParamsTool implements Tool {

    /** Key inside {@link ToolBinding#overrides()} holding the pinned map. */
    public static final String OVERRIDE_KEY = "params";

    private final Tool delegate;
    private final Map<String, Object> pinned;

    private PinnedParamsTool(Tool delegate, Map<String, Object> pinned) {
        this.delegate = delegate;
        this.pinned = pinned;
    }

    /** Wraps {@code delegate} when the agent tool pins parameters; identity otherwise. */
    public static Tool wrap(ToolBinding binding, Tool delegate) {
        if (binding == null || delegate == null) {
            return delegate;
        }
        if (!(binding.overrides().get(OVERRIDE_KEY) instanceof Map<?, ?> map) || map.isEmpty()) {
            return delegate;
        }
        Map<String, Object> pinned = new LinkedHashMap<>();
        map.forEach((k, v) -> pinned.put(String.valueOf(k), v));
        return new PinnedParamsTool(delegate, pinned);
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
