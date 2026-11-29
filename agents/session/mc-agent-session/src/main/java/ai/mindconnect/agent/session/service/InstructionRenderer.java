package ai.mindconnect.agent.session.service;

import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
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
        Map<String, Object> variables = factsOf(context.agent(), context.session());
        // In the order of installation: a later provider replaces what an earlier one set.
        providers.get().forEach(provider -> variables.putAll(provider.variables(context.agent(), context.session())));
        return renderer.render(context.agent().instructions(), variables);
    }

    /**
     * What every template has without any plugin, the plain facts of the agent and the session:
     * {@code agent_name}, {@code user_id}, {@code session_id} and {@code tools}, a list of {@code name}
     * and {@code description}. Here, not contributed: they are what the renderer is handed anyway, and
     * a template must find them whichever plugins are installed. A provider may still replace one.
     */
    static Map<String, Object> factsOf(AgentDefinition agent, Session session) {
        // Not Map.of: a session nobody owns has no user id, and the template's {% if %} wants the null.
        Map<String, Object> facts = new HashMap<>();
        facts.put("agent_name", agent.name());
        facts.put("user_id", session.userId() == null ? null : session.userId().value());
        facts.put("session_id", session.id().value());
        facts.put("tools", agent.tools().stream()
                .map(tool -> Map.of("name", tool.name(),
                        "description", tool.metadata().get("description") instanceof String text ? text : ""))
                .toList());
        return facts;
    }
}
