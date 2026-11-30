package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * Lets an agent expose a registry tool under its own name. The override
 * {@code {"tool": "vector_search"}} means: resolve THAT factory, but present
 * it to the LLM as this {@link ToolBinding}'s {@code name}. An agent can
 * therefore carry the same underlying tool twice without collision — e.g.
 * {@code search_project_docs} pinned to a knowledge store next to the plain
 * session-scoped {@code vector_search} — and the alias name itself documents
 * intent to the model.
 *
 * <p>The <em>name</em> is all this changes. The agent's description is
 * applied by {@link DescribedTool}, for aliased and plain tools alike:
 * carrying it here meant it only ever reached the model when a tool happened
 * to be aliased, which made the description field on every other agent tool
 * look effective while doing nothing.
 *
 * <p>Applied by {@link SpiToolRegistry} before parameter pinning, so pins
 * reference the underlying tool's real parameter names.
 */
public final class AliasTool implements Tool {

    /** Override key naming the registry tool to resolve instead of the agent-tool name. */
    public static final String OVERRIDE_KEY = "tool";

    private final Tool delegate;
    private final String name;

    private AliasTool(Tool delegate, String name) {
        this.delegate = delegate;
        this.name = name;
    }

    /** The registry name to resolve for this agent tool: alias target, else the tool's own name. */
    public static String registryName(ToolBinding binding) {
        return binding.overrides().get(OVERRIDE_KEY) instanceof String target && !target.isBlank()
                ? target
                : binding.name();
    }

    /** Wraps {@code delegate} under the agent tool's name when aliased; identity otherwise. */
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
