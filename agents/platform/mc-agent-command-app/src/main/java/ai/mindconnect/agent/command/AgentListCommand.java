package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Map;

/** {@code mc agent list}: the stored agents, by name. */
record AgentListCommand() implements Command {

    static AgentListCommand read(Arguments arguments) {
        arguments.requireEnd();
        return new AgentListCommand();
    }

    @Override
    public CommandResult execute(CommandContext context) {
        List<AgentSummary> agents = context.runtime().agentManagement().list().stream().map(AgentSummary::of).toList();
        return CommandResult.done(String.join(System.lineSeparator(), agents.stream().map(AgentSummary::line).toList()),
                Map.of("agents", agents));
    }
}
