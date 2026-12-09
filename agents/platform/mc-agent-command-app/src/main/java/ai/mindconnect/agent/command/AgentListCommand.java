package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Map;

/**
 * {@code mc agent list [--dir DIR]}: every agent a session opened in the directory can run on — the
 * project's, the home's, the stored ones and the built-in one — in the order they are looked up in,
 * each with where it comes from; one that another of its name shadows is marked.
 *
 * @param directory {@code null} for the directory of the call
 */
record AgentListCommand(String directory) implements Command {

    static AgentListCommand read(Arguments arguments) {
        String directory = null;
        while (arguments.hasNext()) {
            String word = arguments.next("option");
            if (!word.equals("--dir")) {
                throw Arguments.unknown(word);
            }
            directory = arguments.next("directory after --dir");
        }
        return new AgentListCommand(directory);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        List<AgentSummary> agents = context.agents().all(context.directory(directory)).stream()
                .map(AgentSummary::of).toList();
        return CommandResult.done(String.join(System.lineSeparator(), agents.stream().map(AgentSummary::line).toList()),
                Map.of("agents", agents));
    }
}
