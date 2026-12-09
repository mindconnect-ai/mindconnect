package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Late-bound handle to the {@link ToolRegistry}, breaking the construction
 * cycle for tools that need the registry itself: {@link SpiToolRegistry}
 * builds its factories from the {@code ToolEnvironment}, so the registry
 * cannot be a direct environment service.
 */
public final class ToolRegistryRef {

    private volatile ToolRegistry registry;

    public void set(ToolRegistry registry) {
        this.registry = registry;
    }

    public ToolRegistry get() {
        ToolRegistry current = registry;
        if (current == null) {
            throw new IllegalStateException("ToolRegistry not yet initialised");
        }
        return current;
    }
}
