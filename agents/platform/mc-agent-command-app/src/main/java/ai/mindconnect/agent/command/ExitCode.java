package ai.mindconnect.agent.command;

/** What a call of {@code mc} ends with, for a script to branch on. The values are part of the tool's contract. */
enum ExitCode {

    /** The command did what it was asked; a turn ended with an answer. */
    DONE(0),
    /** An error, or a turn that failed, was cancelled or ended without an answer. */
    FAILED(1),
    /** The call itself is wrong — the arguments, or a model that is not configured. */
    WRONG_CALL(2),
    /** Another process holds the data directory. */
    IN_USE(3),
    /** The session, agent or interruption named is not there. */
    NOT_FOUND(4),
    /** The turn waits for an approval or an answer: {@code mc pending}, {@code mc resume}. */
    WAITING(10),
    /**
     * The session tree still works when {@code --background-wait} has passed: what is left goes on
     * when {@code mc} runs next.
     */
    BUSY(11);

    private final int value;

    ExitCode(int value) {
        this.value = value;
    }

    int value() {
        return value;
    }
}
