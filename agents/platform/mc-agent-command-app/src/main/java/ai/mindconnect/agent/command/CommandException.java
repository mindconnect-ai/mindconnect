package ai.mindconnect.agent.command;

/** A call that ends with {@link #exitCode} and a message to the user, said on stderr. */
final class CommandException extends RuntimeException {

    private final ExitCode exitCode;
    private final boolean showsUsage;

    private CommandException(ExitCode exitCode, String message, boolean showsUsage) {
        super(message);
        this.exitCode = exitCode;
        this.showsUsage = showsUsage;
    }

    /** Arguments that do not fit the command: the usage text follows the message. */
    static CommandException wrongCall(String message) {
        return new CommandException(ExitCode.WRONG_CALL, message, true);
    }

    static CommandException of(ExitCode exitCode, String message) {
        return new CommandException(exitCode, message, false);
    }

    ExitCode exitCode() {
        return exitCode;
    }

    boolean showsUsage() {
        return showsUsage;
    }
}
