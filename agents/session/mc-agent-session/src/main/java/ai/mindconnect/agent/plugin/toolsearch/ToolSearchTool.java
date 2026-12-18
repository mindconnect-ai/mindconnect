package ai.mindconnect.agent.plugin.toolsearch;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * Lets an agent find the tools its definition holds back. What it can find
 * is exactly those: a tool nobody bound to the agent cannot be discovered,
 * so what an agent may do stays readable in its definition.
 */
final class ToolSearchTool implements Tool {

    static final String NAME = "tool_search";
    private static final String QUERY = "query";
    private static final int MAX_RESULTS = 5;
    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Searches this agent's extended toolbox by name or description. Matching tools become "
                    + "available to you as regular tools from your NEXT step on: search first, then call "
                    + "the tool you found. Use it whenever the task needs a capability you do not have.",
            Map.of("type", "object",
                    "properties", Map.of(QUERY, Map.of("type", "string",
                            "description", "What you are looking for, e.g. 'read pdf', 'run python'.")),
                    "required", List.of(QUERY)));

    private final AgentDefinition agent;
    private final Session session;
    private final Supplier<ToolResolver> everyTool;
    private final ToolActivation activation;

    /** @param everyTool every tool of the agent in the session, among them the held-back ones it can find */
    ToolSearchTool(AgentDefinition agent, Session session, Supplier<ToolResolver> everyTool,
                   ToolActivation activation) {
        this.agent = agent;
        this.session = session;
        this.everyTool = everyTool;
        this.activation = activation;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        if (!(call.arguments().get(QUERY) instanceof String query) || query.isBlank()) {
            return ToolOutput.failed("Error: " + NAME + " needs a query");
        }
        List<String> deferred = agent.tools().stream()
                .filter(ToolBinding::deferred)
                .map(ToolBinding::name)
                .toList();
        List<String> words = Arrays.stream(query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+"))
                .filter(word -> !word.isEmpty())
                .toList();
        List<ToolDefinition> found = everyTool.get().toolDefinitions().stream()
                .filter(tool -> deferred.contains(tool.name()))
                .filter(tool -> score(tool, words) > 0)
                .sorted(Comparator.comparingInt((ToolDefinition tool) -> score(tool, words)).reversed()
                        .thenComparing(ToolDefinition::name))
                .limit(MAX_RESULTS)
                .toList();
        if (found.isEmpty()) {
            return ToolOutput.ok("No tool matches '" + query + "'. Searchable: " + String.join(", ", deferred));
        }
        activation.activate(session.id(), found.stream().map(ToolDefinition::name).toList());
        StringBuilder text = new StringBuilder("Available from your next step on:\n");
        found.forEach(tool -> text.append("- ").append(tool.name()).append(": ")
                .append(tool.description()).append('\n'));
        return ToolOutput.ok(text.toString());
    }

    /** Each word found in the name counts 3, in the description 1: the name says best what a tool is for. */
    private static int score(ToolDefinition tool, List<String> words) {
        String name = tool.name().toLowerCase(Locale.ROOT);
        String description = tool.description().toLowerCase(Locale.ROOT);
        return words.stream()
                .mapToInt(word -> (name.contains(word) ? 3 : 0) + (description.contains(word) ? 1 : 0))
                .sum();
    }
}
