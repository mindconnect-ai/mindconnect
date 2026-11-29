package ai.mindconnect.agent.session.api.domain;

import java.util.function.Consumer;

import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;

/**
 * One call of the model — every one the session makes: the rounds of a turn, and what plugins ask
 * on their own, such as a session's title or the summary of a history that no longer fits. A hook
 * on {@link SessionHook#MODEL_CALL} that keeps something from the model therefore keeps it from
 * every call.
 *
 * @param context  for whom the model is asked; its turn is {@code null} for a call that belongs to
 *                 no turn, such as the session's title
 * @param prompt   what is sent — the loop's own prompt, with the agent's model
 *                 settings. A hook that shortens the history changes it here and
 *                 only here: the session keeps every message
 * @param purpose  why the model is asked: {@link #TURN} for a round of the agent's turn, otherwise
 *                 the name of the plugin that asks ({@code session-title}, {@code memory},
 *                 {@code response-review}). A hook that shapes the agent's conversation looks at
 *                 turn calls only; one that keeps data from the model looks at all
 * @param listener where the pieces of the answer go while the model writes it — on to the turn's
 *                 listener, which streams them to whoever follows the turn. An {@code around} hook
 *                 that changes the answer changes what is streamed the same way, through
 *                 {@link #with(Consumer)}. A plain consumer and not the loop's listener port: a
 *                 domain type names no port
 */
public record ModelCall(AgentContext context, LlmPrompt prompt, String purpose, Consumer<TurnStreamEvent> listener) {

    /** The {@link #purpose} of a round of the agent's turn. */
    public static final String TURN = "turn";

    public ModelCall with(LlmPrompt changed) {
        return new ModelCall(context, changed, purpose, listener);
    }

    /**
     * The call with the pieces of the answer going to {@code changed} instead — a listener that
     * changes them and hands them on to {@link #listener()}.
     */
    public ModelCall with(Consumer<TurnStreamEvent> changed) {
        return new ModelCall(context, prompt, purpose, changed);
    }
}
