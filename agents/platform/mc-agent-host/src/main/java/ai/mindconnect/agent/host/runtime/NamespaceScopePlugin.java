package ai.mindconnect.agent.host.runtime;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;

/**
 * The areas that know no agent scope work in the agent's namespace: the LLM configurations ask the
 * shared {@link TenantScope}, which the runtime's {@link ScopeSupplier} is; the workflows keep a scope
 * type of their own, which this one place derives from the runtime's {@link ScopeSupplier}, asked per call.
 */
public final class NamespaceScopePlugin implements Plugin {

    @Override
    public String name() {
        return "namespace-scope";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TenantScope.class, () -> registry.get(ScopeSupplier.class));
        registry.provide(WorkflowPartition.class, () -> () -> namespace(registry));
    }

    private static String namespace(PluginRegistry registry) {
        return registry.get(ScopeSupplier.class).namespace().value();
    }
}
