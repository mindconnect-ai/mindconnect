package ai.mindconnect.agent.session.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.session.api.domain.AgentContext;
import ai.mindconnect.agent.session.api.port.out.PromptVariableProvider;

/**
 * An agent's instructions as the model reads them: the template rendered
 * with what every {@link PromptVariableProvider} contributes. Asked anew
 * for every model call, so a value that changes mid-turn shows.
 */
public final class InstructionRenderer {

    private final PromptRenderer renderer;
    private final Supplier<List<PromptVariableProvider>> providers;

    public InstructionRenderer(PromptRenderer renderer, Supplier<List<PromptVariableProvider>> providers) {
        this.renderer = renderer;
        this.providers = providers;
    }

    public String render(AgentContext context) {
        Map<String, Object> variables = new HashMap<>();
        // In the order of installation: a later provider replaces what an earlier one set.
        providers.get().forEach(provider -> variables.putAll(provider.variables(context.agent(), context.session())));
        return renderer.render(context.agent().instructions(), variables);
    }
}
