package ai.mindconnect.agent.cli;

/**
 * A message kept as a file and sent by its name: {@code commands/review.md} is typed as
 * {@code /review}. What a person asks an agent again and again is written once this way.
 *
 * @param name        what is typed, with its slash
 * @param description the line shown beside the name while it is typed
 * @param body        the message; {@code $ARGUMENTS} in it stands for what is typed after the name
 */
record PromptFile(String name, String description, String body) {

    private static final String ARGUMENTS = "$ARGUMENTS";

    /** The message to send; what was typed after the name follows a body that gives it no place. */
    String message(String argument) {
        if (body.contains(ARGUMENTS)) {
            return body.replace(ARGUMENTS, argument).strip();
        }
        return argument.isEmpty() ? body.strip() : body.strip() + "\n\n" + argument;
    }
}
