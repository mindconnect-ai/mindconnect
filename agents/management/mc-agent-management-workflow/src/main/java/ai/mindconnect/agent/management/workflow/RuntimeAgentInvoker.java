package ai.mindconnect.agent.management.workflow;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.agent.tools.workflow.step.AgentInvoker;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Lets an agent-call workflow step run a turn of the runtime in this
 * process: the agent — stored, or defined by the step — is asked in a session
 * of the run's own, as the user the workflow runs for, and its answer is the
 * step's result.
 */
public final class RuntimeAgentInvoker implements AgentInvoker {

    private final PluginRegistry registry;
    private final WorkflowCaller workflowCaller;
    private final WorkflowAgentCalls calls;

    /** @param timeout how long a step waits for the agent's answer */
    public RuntimeAgentInvoker(PluginRegistry registry, WorkflowCaller workflowCaller, Duration timeout) {
        this.registry = registry;
        this.workflowCaller = workflowCaller;
        this.calls = new WorkflowAgentCalls((session, message) -> new RuntimeChatTurn(registry, session, message),
                timeout);
    }

    @Override
    public String call(String agentName, String message, ToolCallScope caller) {
        return calls.call(agentName, user -> open(registry.get(AgentManagement.class).findAgentByName(agentName)
                        .orElseThrow(() -> new IllegalArgumentException("No agent named '" + agentName + "'"))
                        .sessionSpec(user)),
                message, workflowCaller.of(caller).orElse(null));
    }

    /**
     * Asks the agent the spec describes, in a session that carries it: nothing is stored, so runs with
     * different values in the spec never see each other's, and a stored agent of the same name stays as it is.
     * The session asks what every session asks — that the user may use the agent's name and its model.
     * Without a model the agent runs on the installation's default config.
     */
    @Override
    public String callInline(Map<String, Object> spec, AgentId id, String message, ToolCallScope caller) {
        AgentDefinition agent = definition(spec).withMetadata(AgentDefinition.AGENT_ID, id.value());
        return calls.call(agent.name(), user -> open(SessionSpec.of(user, agent)),
                message, workflowCaller.of(caller).orElse(null));
    }

    private SessionId open(SessionSpec spec) {
        return SessionId.of(registry.get(SessionManagement.class)
                .createSession(spec.withMetadata(ManagedSession.TYPE, WorkflowAgentCalls.SESSION_TYPE)).id().value());
    }

    private AgentDefinition definition(Map<String, Object> spec) {
        String name = text(spec.get("name"));
        if (name == null) {
            throw new IllegalArgumentException("agentSpec needs a 'name'");
        }
        String model = text(spec.get("llmConfigName"));
        String llm = model != null ? model : registry.find(DefaultModel.class).map(DefaultModel::configName)
                .orElseThrow(() -> new IllegalArgumentException("agentSpec of '" + name
                        + "' needs an 'llmConfigName': the installation has no default config"));
        String description = text(spec.get("description"));
        String instructions = text(spec.get("systemPrompt"));
        return AgentDefinition.of(name, llm)
                .withDescription(description == null ? "" : description)
                .withInstructions(instructions == null ? "" : instructions)
                .withToolBindings(tools(spec.get("tools")));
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
