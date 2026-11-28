package ai.mindconnect.extension.demo;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The game master's way of saving the game: called after a turn that changed
 * something, it writes the character's state into the adventure that belongs
 * to the session the tool was resolved for. Adventures are keyed by their
 * session, so the model never handles ids and the lookup is one read.
 */
final class StateTool implements Tool {

    private final DemoStore<Adventure> adventures;
    private final String sessionId;

    StateTool(DemoStore<Adventure> adventures, String sessionId) {
        this.adventures = adventures;
        this.sessionId = sessionId;
    }

    @Override
    public ToolDefinition definition() {
        return ToolDefinition.of("demo_state", "Saves the player's state for this adventure: hitPoints, inventory (comma-separated), note "
                + "(one line: where the player is and what is going on) and status (RUNNING, WON or LOST). "
                + "Call it after every turn that changed something.", Schema.object()
                .prop("hitPoints", Schema.integer().description("Current hit points"))
                .prop("inventory", Schema.string().description("Everything the player carries, comma-separated"))
                .prop("note", Schema.string().description("Where the player is and what is going on, one line"))
                .prop("status", Schema.enumOf("RUNNING", "WON", "LOST"))
                .require("hitPoints", "status"));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        // Adventures are keyed by their session, so the one of this session is one lookup.
        Optional<Adventure> current = sessionId == null ? Optional.empty() : adventures.find(sessionId);
        if (current.isEmpty()) {
            return "No adventure is running in this session; nothing saved.";
        }
        int hitPoints = arguments.get("hitPoints") instanceof Number n ? n.intValue()
                : Integer.parseInt(String.valueOf(arguments.getOrDefault("hitPoints", "10")));
        List<String> inventory = Arrays.stream(String.valueOf(arguments.getOrDefault("inventory", "")).split(","))
                .map(String::strip).filter(s -> !s.isEmpty()).toList();
        var state = new Adventure.CharacterState(hitPoints, inventory,
                String.valueOf(arguments.getOrDefault("note", "")), String.valueOf(arguments.getOrDefault("status", "RUNNING")));
        adventures.save(current.get().withState(state));
        return "Saved: " + hitPoints + " HP, " + inventory.size() + " item(s), status " + state.status() + ".";
    }
}
