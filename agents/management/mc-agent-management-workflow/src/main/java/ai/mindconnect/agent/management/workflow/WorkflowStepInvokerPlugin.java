package ai.mindconnect.agent.management.workflow;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.step.AgentInvokers;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Lets the agent-call and tool-call steps of a workflow run on this runtime: its agents and the tools of its
 * registry. The steps are made by {@code ServiceLoader}, without anything handed in, so the invokers go through
 * the static {@link AgentInvokers} and {@link ToolInvokers}. Only where the runtime has a tool registry.
 */
public final class WorkflowStepInvokerPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(WorkflowStepInvokerPlugin.class);

    /** How long an agent-call step waits for the agent's answer. */
    public static final Setting<Duration> AGENT_CALL_TIMEOUT = Setting.duration("workflow.agent-call-timeout",
            "how long an agent-call workflow step waits for the agent's answer, e.g. 10m").defaultsTo(Duration.ofMinutes(10));

    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "workflow-step-invokers";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(AGENT_CALL_TIMEOUT);
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
    }

    /** Every plugin is installed: whether there is a tool registry is known now. */
    private void prepare() {
        if (!installedIn.provides(ToolRegistry.class)) {
            return;
        }
        WorkflowCaller workflowCaller = new WorkflowCaller(installedIn.find(ScopeSupplier.class).orElse(null));
        AgentInvokers.set(new RuntimeAgentInvoker(installedIn, workflowCaller, installedIn.getSetting(AGENT_CALL_TIMEOUT)));
        log.info("Agent-call workflow step wired to the in-process agent runtime");
        ToolInvokers.set(new RuntimeToolInvoker(installedIn.supplier(ToolRegistry.class), workflowCaller));
        log.info("Tool-call workflow step wired to the runtime's tool registry");
    }
}
