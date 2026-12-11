package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.workflow.execution.BaseStepInstance;
import java.util.Locale;
import java.util.Map;

/**
 * Executes an {@link AgentCallData}: resolves the message against the workflow
 * scope, runs one full chat turn on the named agent or the one the step defines
 * inline (fresh session — tools, sub-agents and reviewers included) and stores
 * the agent's final answer as the step result.
 */
public class AgentCallStep extends BaseStepInstance<AgentCallData> {

    @Override
    public void execute() {
        AgentCallData cfg = getConfig();
        // A workflow from a project may only call the agents the agent that
        // started it may call — and never define one of its own.
        CallerLimits limits = getWorkflowContext() == null ? null
                : getWorkflowContext().getAttribute(CallerLimits.class);
        // On whose behalf: the host puts the caller's scope on the run; a run
        // started for nobody in particular has none.
        ToolCallScope caller = getWorkflowContext() == null ? null
                : getWorkflowContext().getAttribute(ToolCallScope.class);
        boolean inline = cfg.getAgentSpec() != null && !cfg.getAgentSpec().isEmpty();
        if (limits != null && inline) {
            throw new IllegalStateException("agent-call step '" + cfg.getName()
                    + "': a project workflow cannot define an agent inline");
        }
        if (!inline && (cfg.getAgent() == null || cfg.getAgent().isBlank())) {
            throw new IllegalArgumentException("agent-call step '" + cfg.getName()
                    + "': neither agent nor agentSpec configured");
        }
        String message = resolveString(cfg.getMessage());
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("agent-call step '" + cfg.getName() + "': no message configured");
        }
        if (inline) {
            @SuppressWarnings("unchecked")
            Map<String, Object> spec = (Map<String, Object>) resolveDeep(cfg.getAgentSpec());
            String workflow = getWorkflowContext() == null ? null : getWorkflowContext().getId();
            logDebug("calling inline agent '%s'", spec.get("name"));
            setResult(AgentInvokers.require().callInline(spec, inlineAgentId(workflow, cfg.getName()), message, caller));
            return;
        }
        String agentName = cfg.getAgent().trim();
        if (limits != null) {
            limits.checkAgent(cfg.getName(), agentName);
        }
        logDebug("calling agent '%s'", agentName);
        setResult(AgentInvokers.require().call(agentName, message, caller));
    }

    /**
     * The id of the agent {@code step} of {@code workflow} defines inline: the same in every run of the step,
     * and unlike the random ids stored agents get, so it names no stored agent.
     */
    static AgentId inlineAgentId(String workflow, String step) {
        String id = "workflow" + (workflow == null ? "" : "." + slug(workflow)) + "." + slug(step == null ? "step" : step);
        return AgentId.of(id.length() > 128 ? id.substring(0, 128) : id);
    }

    private static String slug(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-");
    }

    /** Expression-resolves every string value in a nested map/list structure. */
    private Object resolveDeep(Object value) {
        if (value instanceof String s) {
            return resolveExpression(s);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new java.util.LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), resolveDeep(v)));
            return out;
        }
        if (value instanceof java.util.List<?> list) {
            return list.stream().map(this::resolveDeep).toList();
        }
        return value;
    }

    private String resolveString(String value) {
        if (value == null) return null;
        Object resolved = resolveExpression(value);
        return resolved == null ? null : resolved.toString();
    }
}
