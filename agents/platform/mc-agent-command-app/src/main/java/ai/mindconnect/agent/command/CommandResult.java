package ai.mindconnect.agent.command;

/**
 * What a command printed and ends with: {@code text} for a person, {@code json} — a value the
 * mapper writes as one object — for a script that called with {@code --json}.
 *
 * @param text    what text mode prints; empty for nothing
 * @param problem what went wrong beside it, said on stderr; {@code null} for nothing
 */
record CommandResult(ExitCode exitCode, String text, Object json, String problem) {

    static CommandResult done(String text, Object json) {
        return new CommandResult(ExitCode.DONE, text, json, null);
    }

    /** This result, of a call that also has a problem to tell and ends with its exit code. */
    CommandResult withProblem(ExitCode exitCode, String problem) {
        return new CommandResult(exitCode, text, json, problem);
    }
}
