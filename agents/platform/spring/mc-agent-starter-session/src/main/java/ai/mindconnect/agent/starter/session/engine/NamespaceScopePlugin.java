package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;

/**
 * The areas that know no agent scope work in the agent's namespace: the LLM configurations and the
 * workflows keep their own scope types, so neither depends on the agents, and this one place derives
 * both from the runtime's {@link ScopeSupplier}, asked per call.
 */
final class NamespaceScopePlugin implements Plugin {

    @Override
    public String name() {
        return "namespace-scope";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmScopeSupplier.class, () -> () -> namespace(registry));
        registry.provide(WorkflowPartition.class, () -> () -> namespace(registry));
    }

    private static String namespace(PluginRegistry registry) {
        return registry.get(ScopeSupplier.class).namespace().value();
    }
}
