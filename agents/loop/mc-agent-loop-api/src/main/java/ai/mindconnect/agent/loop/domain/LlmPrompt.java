package ai.mindconnect.agent.loop.domain;

import java.util.List;

/**
 * Everything one model call is given: the model settings of the agent, the
 * instructions, the tools on offer and the conversation. The round puts it together anew for every call, so a
 * skill loaded or a tool that turned up mid-turn shows in the next one, and
 * the model adapter only translates it — it holds neither instructions nor
 * tools of its own.
 *
 * @param modelSettings the agent's model settings — which model, how warm — so
 *                      the model is stated once, with the agent; what they leave
 *                      open the adapter fills in
 * @param instructions the system prompt; empty for none
 * @param tool         the tools the model may call
 * @param history      the conversation, as the turn's journal holds it
 */
public record LlmPrompt(ModelSettings modelSettings, String instructions, List<ToolDefinition> tool,
                        List<TurnMessage> history) {

    public LlmPrompt {
        modelSettings = modelSettings == null ? ModelSettings.NONE : modelSettings;
        instructions = instructions == null ? "" : instructions;
        tool = List.copyOf(tool);
        history = List.copyOf(history);
    }
}
