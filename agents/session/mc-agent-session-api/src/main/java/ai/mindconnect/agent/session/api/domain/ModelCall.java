package ai.mindconnect.agent.session.api.domain;

import ai.mindconnect.agent.loop.domain.LlmPrompt;

/**
 * One call of the model.
 *
 * @param prompt what is sent — the loop's own prompt, with the agent's model
 *               settings. A hook that shortens the history changes it here and
 *               only here: the session keeps every message
 */
public record ModelCall(AgentContext context, LlmPrompt prompt) {

    public ModelCall with(LlmPrompt changed) {
        return new ModelCall(context, changed);
    }
}
