package ai.mindconnect.agent.plugin.subagent;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.common.NotFoundException;

/** Lets a child session tell the session it was started from something, without ending its own work. */
final class SendToParentTool implements Tool {

    static final String NAME = "send_to_parent";
    private static final String MESSAGE = "message";
    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Sends a message to the session this one was started from. Its agent reads the message "
                    + "and reacts to it. Use it to report what you found or to raise something the "
                    + "other session has to know; your own work goes on.",
            Map.of("type", "object",
                    "properties", Map.of(MESSAGE, Map.of("type", "string",
                            "description", "What to tell the other session, standing on its own: "
                                    + "it has not seen what you did.")),
                    "required", List.of(MESSAGE)));

    private final Supplier<TurnService> turns;
    private final Session session;

    SendToParentTool(Supplier<TurnService> turns, Session session) {
        this.turns = turns;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        if (session.parentId().isEmpty()) {
            return ToolOutput.failed("Error: this session was not started from another one");
        }
        if (!(call.arguments().get(MESSAGE) instanceof String message) || message.isBlank()) {
            return ToolOutput.failed("Error: " + NAME + " needs a message");
        }
        try {
            // Marked with where it comes from: the parent's agent must be
            // able to tell it from what its user says.
            TurnId turnId = turns.get().submit(TurnRequest.of(session.parentId().orElseThrow(),
                    List.of(new ContentPart.Text("[Message from sub-session " + session.id().value() + "]\n"
                            + message))), TurnListener.NOBODY);
            return ToolOutput.ok("The message was delivered; the other session answers it in turn "
                    + turnId.value() + ".");
        } catch (IllegalArgumentException | NotFoundException e) {
            return ToolOutput.failed("Error: the message could not be delivered — " + e.getMessage());
        }
    }
}
