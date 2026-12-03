package ai.mindconnect.agent.session.service;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.ToolOfferPolicy;

/**
 * The session's hooks around the one {@link ModelGateway}, for one turn: the
 * loop asks this gateway as it would ask any other and never learns of the
 * hooks. The instructions, the tools on offer and the call itself are each a
 * hook point, run anew for every call — a skill loaded or a tool found
 * mid-turn shows in the next one.
 */
public final class HookedModelGateway implements ModelGateway {

    private final ModelGateway gateway;
    private final HookRunner hookRunner;
    private final AgentContext context;
    private final ToolOfferPolicy toolOfferPolicy;

    public HookedModelGateway(ModelGateway gateway, HookRunner hookRunner, AgentContext context,
                              ToolOfferPolicy toolOfferPolicy) {
        this.gateway = gateway;
        this.hookRunner = hookRunner;
        this.context = context;
        this.toolOfferPolicy = toolOfferPolicy;
    }

    @Override
    public LlmAnswer ask(TurnId turnId, SessionId sessionId, LlmPrompt prompt, TurnEventListener listener,
                         BooleanSupplier cancelRequested) {
        String instructions = hookRunner.run(SessionHook.INSTRUCTIONS, context, asked -> prompt.instructions());
        // Starts from what exists and the agent names; who may see what is the hooks' business. The answer
        // tool is the turn's, not the agent's: no hook may take it from a turn that has to give its answer.
        // The runtime finishes the offer itself, after every hook.
        List<ToolDefinition> offered = new ArrayList<>(toolOfferPolicy.finish(context,
                hookRunner.run(SessionHook.TOOL_OFFER, context, asked -> prompt.tools().stream()
                        .filter(tool -> !tool.name().equals(TurnHistory.ANSWER_TOOL) && asked.agent().uses(tool.name()))
                        .toList())));
        prompt.tools().stream().filter(tool -> tool.name().equals(TurnHistory.ANSWER_TOOL)).forEach(offered::add);
        LlmPrompt hooked = prompt.withInstructions(instructions).withTools(offered);
        return hookRunner.run(SessionHook.MODEL_CALL, new ModelCall(context, hooked, ModelCall.TURN, listener::onEvent),
                call -> gateway.ask(turnId, sessionId, call.prompt(), call.listener()::accept, cancelRequested));
    }

    @Override
    public OptionalInt contextWindowTokens(ModelSettings settings) {
        return gateway.contextWindowTokens(settings);
    }

    @Override
    public void cancel(TurnId turnId) {
        gateway.cancel(turnId);
    }
}
