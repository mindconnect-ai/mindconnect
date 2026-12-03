package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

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
 * @param tools        the tools on offer
 * @param toolChoice   which of them the model may call; {@link ToolChoice#AUTO} when null
 * @param history      the conversation, as the turn's journal holds it
 */
public record LlmPrompt(ModelSettings modelSettings, String instructions, List<ToolDefinition> tools,
                        ToolChoice toolChoice, List<TurnMessage> history) {

    public LlmPrompt {
        modelSettings = modelSettings == null ? ModelSettings.NONE : modelSettings;
        instructions = instructions == null ? "" : instructions;
        tools = List.copyOf(tools);
        toolChoice = toolChoice == null ? ToolChoice.AUTO : toolChoice;
        history = List.copyOf(history);
    }

    /** Copy that sends this conversation instead; the rest stays. */
    public LlmPrompt withHistory(List<TurnMessage> changed) {
        return new LlmPrompt(modelSettings, instructions, tools, toolChoice, changed);
    }

    /** Copy with these instructions instead; the rest stays. */
    public LlmPrompt withInstructions(String changed) {
        return new LlmPrompt(modelSettings, changed, tools, toolChoice, history);
    }

    /** Copy that offers these tools instead; the rest stays. */
    public LlmPrompt withTools(List<ToolDefinition> changed) {
        return new LlmPrompt(modelSettings, instructions, changed, toolChoice, history);
    }

    /**
     * Copy with the last user message of the conversation changed by {@code change} — where a hook
     * adds to what the user asked, for the model only. Unchanged when there is no user message.
     */
    public LlmPrompt withLastUserMessage(UnaryOperator<TurnMessage> change) {
        List<TurnMessage> changed = new ArrayList<>(history);
        for (int i = changed.size() - 1; i >= 0; i--) {
            if (changed.get(i).type() == TurnMessage.Type.USER) {
                changed.set(i, change.apply(changed.get(i)));
                return withHistory(changed);
            }
        }
        return this;
    }
}
