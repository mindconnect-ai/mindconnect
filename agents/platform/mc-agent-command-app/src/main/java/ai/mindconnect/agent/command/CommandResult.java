package ai.mindconnect.agent.command;

/**
 * What a command printed and ends with: {@code text} for a person, {@code json} — a value the
 * mapper writes as one object — for a script that called with {@code --json}.
 *
 * @param text what text mode prints; empty for nothing
 */
record CommandResult(ExitCode exitCode, String text, Object json) {

    static CommandResult done(String text, Object json) {
        return new CommandResult(ExitCode.DONE, text, json);
    }
}
