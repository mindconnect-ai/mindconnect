package ai.mindconnect.agent.plugin.toolsearch;

import ai.mindconnect.agent.session.api.port.out.SessionStore;
import java.util.ArrayList;
import java.util.function.Supplier;
import ai.mindconnect.agent.session.api.port.out.ToolActivation;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Tool search: an agent's held-back tools are left out of the model call
 * until the agent has searched for them. Without this plugin a held-back
 * tool is offered like any other — the binding is a wish, this is what
 * grants it.
 */
public final class ToolSearchPlugin implements Plugin {

    private Supplier<ToolActivation> activation;

    @Override
    public String name() {
        return "tool-search";
    }

    @Override
    public void install(PluginRegistry registry) {
        // The tools a session found are kept with the session, wherever the sessions are kept.
        registry.provideDefault(ToolActivation.class, () -> new SessionToolActivation(registry.supplier(SessionStore.class)));
        activation = registry.supplier(ToolActivation.class);
        SessionToolResolver everyTool = SessionToolResolver.combined(() -> registry.all(SessionToolResolver.class));
        // Asked only when the tool runs: binding every resolver here would bind this one again, without end.
        registry.contribute(SessionToolResolver.class, (agent, session) -> ToolResolver.of(List.of(
                new ToolSearchTool(agent, session, () -> everyTool.forSession(agent, session), activation.get()))));

        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            List<String> deferred = context.agent().tools().stream()
                    .filter(ToolBinding::deferred).map(ToolBinding::name).toList();
            if (deferred.isEmpty()) {
                return tools;
            }
            Set<String> found = activation.get().activated(context.session().id());
            List<ToolDefinition> offered = new ArrayList<>(tools.stream()
                    .filter(tool -> !deferred.contains(tool.name()) || found.contains(tool.name()))
                    .toList());
            offered.add(ToolSearchTool.DEFINITION);
            return offered;
        });
    }
}
