package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * Shows a registry tool under the binding's own name ({@link ToolBinding#forTool}),
 * so an agent can carry the same underlying tool twice without collision.
 *
 * <p>Applied before parameter pinning, so pins
 * reference the underlying tool's real parameter names.
 */
public final class AliasTool implements Tool {

    /** The metadata key naming the registry tool to resolve instead of the binding's name: {@link ToolBinding#TOOL}. */
    public static final String OVERRIDE_KEY = ToolBinding.TOOL;

    private final Tool delegate;
    private final String name;

    private AliasTool(Tool delegate, String name) {
        this.delegate = delegate;
        this.name = name;
    }

    /** The registry name to resolve for this binding: alias target, else the binding's own name. */
    public static String registryName(ToolBinding binding) {
        return binding.tool().orElse(binding.name());
    }

    /** Wraps {@code delegate} under the binding's name when aliased; identity otherwise. */
    public static Tool wrap(ToolBinding binding, Tool delegate) {
        if (binding == null || delegate == null
                || registryName(binding).equals(binding.name())) {
            return delegate;
        }
        return new AliasTool(delegate, binding.name());
    }

    @Override
    public ToolDefinition definition() {
        ToolDefinition underlying = delegate.definition();
        return new ToolDefinition(name, underlying.description(), underlying.parametersSchema());
    }

    @Override
    public boolean needsApproval() {
        return delegate.needsApproval();
    }

    /** The underlying tool reads the call under its own name. */
    @Override
    public ToolOutput execute(ToolCall call) {
        return delegate.execute(new ToolCall(call.callId(), delegate.definition().name(), call.arguments()));
    }
}
