package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.agent.tools.workflow.step.AgentInvoker;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Lets an agent-call workflow step run a turn of the runtime in this
 * process: the named agent is asked in a session of the run's own, as the
 * user the workflow runs for, and its answer is the step's result.
 */
final class RuntimeAgentInvoker implements AgentInvoker {

    private final PluginRegistry registry;
    private final WorkflowCaller workflowCaller;
    private final WorkflowAgentCalls calls;

    /** @param timeout how long a step waits for the agent's answer */
    RuntimeAgentInvoker(PluginRegistry registry, WorkflowCaller workflowCaller, Duration timeout) {
        this.registry = registry;
        this.workflowCaller = workflowCaller;
        this.calls = new WorkflowAgentCalls(
                name -> agents().findAgentByName(name).map(agent -> agent.id()),
                (agent, user) -> {
                    SessionManagement sessionManagement = registry.get(SessionManagement.class);
                    ManagedAgent stored = agents().findAgentById(agent)
                            .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agent.value()));
                    return SessionId.of(sessionManagement.createSession(stored.sessionSpec(user)
                            .withMetadata(ManagedSession.TYPE, WorkflowAgentCalls.SESSION_TYPE)).id().value());
                },
                (session, message) -> new RuntimeChatTurn(registry,
                        session, message),
                timeout);
    }

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }

    @Override
    public String call(String agentName, String message, ToolCallScope caller) {
        return calls.call(agentName, message, workflowCaller.of(caller).orElse(null));
    }

    /**
     * Creates the agent a step describes inline, or brings the stored one of
     * that name up to the description: what the spec leaves out stays as it
     * is, the tools are the ones it names. A new agent without a model runs
     * on the installation's default config.
     *
     * <p>As the user the run is for, who has to be allowed to manage the agent: a step writes an agent
     * definition, and a workflow anyone may run is no way around who may shape agents. A run for nobody in
     * particular writes in the scope it runs in.
     */
    @Override
    public String upsertAgent(Map<String, Object> spec, ToolCallScope caller) {
        Optional<UserId> user = workflowCaller.of(caller).flatMap(ToolCallScope::userId);
        if (user.isEmpty()) {
            return upsert(spec);
        }
        ScopeSupplier scope = registry.get(ScopeSupplier.class);
        try {
            return scope.callIn(TokenGroupAttribute.forUser(scope.get(), user.get()), () -> upsert(spec));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String upsert(Map<String, Object> spec) {
        String name = text(spec.get("name"));
        if (name == null) {
            throw new IllegalArgumentException("agentSpec needs a 'name'");
        }
        String instructions = text(spec.get("systemPrompt"));
        String description = text(spec.get("description"));
        String model = text(spec.get("llmConfigName"));
        List<ToolBinding> tools = tools(spec.get("tools"));

        Optional<ManagedAgent> stored = agents().findAgentByName(name);
        if (stored.isEmpty()) {
            String llm = model != null ? model : registry.find(DefaultModel.class).map(DefaultModel::configName)
                    .orElseThrow(() -> new IllegalArgumentException("agentSpec of '" + name
                            + "' needs an 'llmConfigName': the installation has no default config"));
            agents().create(ManagedAgent.of(AgentDefinition.of(name, llm)
                    .withDescription(description == null ? "" : description)
                    .withInstructions(instructions == null ? "" : instructions)
                    .withToolBindings(tools)));
        } else {
            agents().update(stored.get().id(), stored.get().version(), current -> {
                AgentDefinition before = current.definition();
                return current.withDefinition(before.withName(name)
                        .withDescription(description != null ? description : before.description())
                        .withInstructions(instructions != null ? instructions : before.instructions())
                        .withModelSettings(model != null ? ModelSettings.of(model) : before.modelSettings())
                        .withToolBindings(tools));
            });
        }
        return name;
    }

    private static List<ToolBinding> tools(Object raw) {
        List<ToolBinding> tools = new ArrayList<>();
        if (raw instanceof List<?> listed) {
            for (Object entry : listed) {
                if (!(entry instanceof Map<?, ?> tool) || text(tool.get("name")) == null) {
                    continue;
                }
                Map<String, Object> overrides = new LinkedHashMap<>();
                if (tool.get("overrides") instanceof Map<?, ?> given) {
                    given.forEach((key, value) -> overrides.put(String.valueOf(key), value));
                }
                // Shortcut: "tool" may sit next to "name" instead of inside overrides.
                if (tool.get(ToolBinding.TOOL) instanceof String alias && !alias.isBlank()) {
                    overrides.putIfAbsent(ToolBinding.TOOL, alias);
                }
                tools.add(ToolBindingId.entry(text(tool.get("name")))
                        .withOverrides(overrides)
                        .withDescription(text(tool.get("description"))));
            }
        }
        return tools;
    }

    private static String text(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }
}
