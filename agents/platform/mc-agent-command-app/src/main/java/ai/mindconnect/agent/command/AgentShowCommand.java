package ai.mindconnect.agent.command;

/**
 * {@code mc agent show <name> [--dir DIR]}: the agent of that name a session opened in the directory
 * runs on, and where it comes from.
 *
 * @param directory {@code null} for the directory of the call
 */
record AgentShowCommand(String name, String directory) implements Command {

    static AgentShowCommand read(Arguments arguments) {
        String name = arguments.next("agent name");
        String directory = arguments.nextIs("--dir") ? arguments.next("directory after --dir") : null;
        arguments.requireEnd();
        return new AgentShowCommand(name, directory);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        AgentSummary agent = context.agents().find(name, context.directory(directory)).map(AgentSummary::of)
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "There is no agent " + name));
        return CommandResult.done(agent.lines(), agent);
    }
}
