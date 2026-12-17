package ai.mindconnect.agent.session.port.out;

import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A model call a plugin makes on its own — a summary, a review, a title — asked through the
 * session's {@link SessionHook#MODEL_CALL} hooks like every round of a turn, so a hook that keeps
 * personal data from the model sees it too.
 */
public final class SideModelCall {

    private SideModelCall() {
    }

    /**
     * The answer's text, its messages joined by line breaks.
     *
     * @param purpose the name of the plugin that asks, see {@link ModelCall#purpose()}
     * @param callId  what the gateway files the call under in place of a turn id
     */
    public static String ask(PluginRegistry registry, AgentContext context, LlmPrompt prompt, String purpose,
                             String callId) {
        return text(answer(registry, context, prompt, purpose, callId));
    }

    /** The answer as it came, for a caller that must know whether it was {@linkplain LlmAnswer#truncated() cut off}. */
    public static LlmAnswer answer(PluginRegistry registry, AgentContext context, LlmPrompt prompt, String purpose,
                                   String callId) {
        return registry.run(SessionHook.MODEL_CALL, new ModelCall(context, prompt, purpose, event -> { }),
                call -> registry.get(ModelGateway.class).ask(ModelRequest.of(TurnId.of(callId), context.session().id(),
                        call.prompt()).withListener(call.listener()::accept)));
    }

    /** The answer's messages joined by line breaks. */
    public static String text(LlmAnswer answer) {
        return answer.messages().stream().map(TurnMessage::text).collect(Collectors.joining("\n"));
    }
}
