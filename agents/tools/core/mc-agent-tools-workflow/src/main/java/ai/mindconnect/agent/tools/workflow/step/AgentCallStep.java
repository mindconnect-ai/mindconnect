package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.workflow.execution.BaseStepInstance;
import ai.mindconnect.workflow.execution.BaseStepContainerInstance;
import ai.mindconnect.workflow.execution.ForEachStep;
import ai.mindconnect.workflow.execution.StepContainerInstance;
import ai.mindconnect.workflow.execution.WorkflowContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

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
            Object workflowId = getWorkflowContext() == null ? null
                    : getWorkflowContext().getAttribute(WorkflowContext.STORED_WORKFLOW_ID);
            if (!(workflowId instanceof String stored) || stored.isBlank()) {
                throw new IllegalStateException("agent-call step '" + cfg.getName()
                        + "': an agent defined inline needs a stored workflow to be named after, and this run is"
                        + " of none");
            }
            logDebug("calling inline agent '%s'", spec.get("name"));
            setResult(AgentInvokers.require().callInline(spec, inlineAgentId(stored, stepPath()), message, caller));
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
     * Where this step sits in its workflow, by the names its definition gives: the steps around it, outermost
     * first — a called workflow's call among them —, and its own; without the workflow's name, which may change
     * while its id stays, and without a for-each's iterations, so every iteration and every run is the same.
     */
    private List<String> stepPath() {
        List<String> names = new ArrayList<>();
        names.add(getConfig().getName());
        StepContainerInstance<?> at = getContainer();
        while (at instanceof BaseStepContainerInstance<?> container && container.getParent() != null) {
            // An iteration's block is the for-each's own doing, named by its index.
            if (!(container.getParent() instanceof ForEachStep)) {
                names.add(container.getConfig().getName());
            }
            at = container.getParent();
        }
        Collections.reverse(names);
        return names;
    }

    /**
     * The id of the agent the step at {@code stepPath} of the workflow stored under {@code workflowId} defines
     * inline: the same in every run of the step, another for every other step or workflow — a hash of the two
     * behind the step's name for the reader —, and unlike the random ids stored agents get, so it names no
     * stored agent.
     */
    static AgentId inlineAgentId(String workflowId, List<String> stepPath) {
        String path = stepPath.stream().map(String::valueOf).collect(Collectors.joining("/"));
        // Length-prefixed, so no two pairs make the same text.
        String pair = workflowId.length() + ":" + workflowId + "/" + path;
        String name = slug(stepPath.isEmpty() ? "step" : String.valueOf(stepPath.get(stepPath.size() - 1)));
        return AgentId.of("workflow." + (name.length() > 40 ? name.substring(0, 40) : name) + "." + sha256(pair));
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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
