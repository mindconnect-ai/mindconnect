package ai.mindconnect.agent.command;

/** {@code mc agent show <name>}: one stored agent. */
record AgentShowCommand(String name) implements Command {

    static AgentShowCommand read(Arguments arguments) {
        AgentShowCommand command = new AgentShowCommand(arguments.next("agent name"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        AgentSummary agent = context.runtime().agentManagement().findByName(name).map(AgentSummary::of)
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "There is no stored agent " + name));
        return CommandResult.done(agent.lines(), agent);
    }
}
