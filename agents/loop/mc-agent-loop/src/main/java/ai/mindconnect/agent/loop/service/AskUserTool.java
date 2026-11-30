package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * Lets the agent put a question to the user. The tool does not wait for the
 * answer: the call stays open, the turn comes back with an interruption of
 * kind {@link Interruption#USER_INPUT}, and what the user answers when the
 * turn is resumed is the call's result.
 */
public final class AskUserTool implements Tool {

    /** The name the agent calls it by. */
    public static final String NAME = "ask_user";
    /** The argument the agent puts its question in, and where the interruption's details carry it ({@link Interruption#question()}). */
    public static final String QUESTION = Interruption.QUESTION;

    private static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Asks the user a question and returns the answer. Use it when you cannot go on "
                    + "without something only the user knows or decides.",
            Map.of("type", "object",
                    "properties", Map.of(QUESTION, Map.of("type", "string",
                            "description", "The question, as the user should read it")),
                    "required", List.of(QUESTION)));

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        if (!(call.arguments().get(QUESTION) instanceof String question) || question.isBlank()) {
            return ToolOutput.failed("Error: " + NAME + " needs a question");
        }
        return ToolOutput.interrupt(Interruption.USER_INPUT, Map.of(QUESTION, question));
    }
}
