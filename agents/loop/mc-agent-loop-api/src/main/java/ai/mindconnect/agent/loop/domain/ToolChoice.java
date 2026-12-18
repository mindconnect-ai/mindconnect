package ai.mindconnect.agent.loop.domain;

/**
 * Which of the tools on offer the model may call in one call, as a provider's {@code tool_choice}
 * says it; the model adapter translates it. The tools stay on offer whatever the choice: a
 * conversation that holds tool calls needs their definitions.
 *
 * @param type what the model may do
 * @param name the one tool it must call, for {@link Type#TOOL}; {@code null} otherwise
 */
public record ToolChoice(Type type, String name) {

    public enum Type {
        /** The model decides whether to call a tool. */
        AUTO,
        /** The model must call one of the tools. */
        ANY,
        /** The model must call the tool named. */
        TOOL,
        /** The model may call no tool and answers in text. */
        NONE
    }

    public static final ToolChoice AUTO = new ToolChoice(Type.AUTO, null);
    public static final ToolChoice ANY = new ToolChoice(Type.ANY, null);
    public static final ToolChoice NONE = new ToolChoice(Type.NONE, null);

    public ToolChoice {
        if ((type == Type.TOOL) != (name != null)) {
            throw new IllegalArgumentException("A tool choice names a tool exactly when its type is TOOL: " + type);
        }
    }

    public static ToolChoice tool(String name) {
        return new ToolChoice(Type.TOOL, name);
    }
}
