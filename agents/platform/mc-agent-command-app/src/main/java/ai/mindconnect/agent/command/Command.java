package ai.mindconnect.agent.command;

/** One command of {@code mc}, its arguments read: what it does against the runtime of this call. */
interface Command {

    /**
     * Whether the command may start a turn: then the model has to be ready before the runtime is
     * built, and the runtime runs the work on its queue. One that runs none leaves that work queued.
     */
    default boolean runsTurn() {
        return false;
    }

    CommandResult execute(CommandContext context);
}
