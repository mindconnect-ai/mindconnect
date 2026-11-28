package ai.mindconnect.agent.runtime.service;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.runtime.api.domain.ModelRequest;
import ai.mindconnect.agent.runtime.api.domain.TurnId;
import ai.mindconnect.agent.runtime.api.hook.AgentContext;
import ai.mindconnect.agent.runtime.api.hook.ModelCall;
import ai.mindconnect.agent.runtime.api.hook.RuntimeHook;
import ai.mindconnect.agent.runtime.api.port.out.ModelGateway;

import java.util.List;

/**
 * The loop's model, for one turn: takes the prompt the round put together
 * and lets the session's hooks have their say before the gateway is asked.
 * The instructions, the tools on offer and the call itself are each a hook
 * point, run anew for every call — a skill loaded or a tool found mid-turn
 * shows in the next one.
 */
public final class GatewayLlmProvider implements LlmProvider {

    private final ModelGateway gateway;
    private final HookRunner hooks;
    private final AgentContext context;

    public GatewayLlmProvider(ModelGateway gateway, HookRunner hooks, AgentContext context) {
        this.gateway = gateway;
        this.hooks = hooks;
        this.context = context;
    }

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
        String instructions = hooks.run(RuntimeHook.INSTRUCTIONS, context, asked -> prompt.instructions());
        // Starts from what exists and the agent names; who may see what is the hooks' business.
        List<ToolDefinition> offered = hooks.run(RuntimeHook.TOOL_OFFER, context, asked ->
                prompt.tool().stream().filter(tool -> asked.agent().uses(tool.name())).toList());
        ModelRequest request = new ModelRequest(context.turnId(), context.agent().modelSettings(), instructions,
                prompt.history(), offered);
        return hooks.run(RuntimeHook.MODEL_CALL, new ModelCall(context, request),
                call -> gateway.ask(call.request(), events));
    }

    @Override
    public void cancel(String requestId) {
        gateway.cancel(TurnId.of(requestId));
    }
}
