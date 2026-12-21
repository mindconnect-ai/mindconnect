package ai.mindconnect.agent.cli;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.management.domain.ManagedSession;

/**
 * What can be typed with a slash beyond the commands the REPL runs itself: the commands that join
 * the CLI as beans, and the prompt files of the user and the session's project. A command wins over
 * a prompt file of its name, so a file in someone else's repository cannot take a command's place.
 */
public final class SlashCommandCatalog {

    private final List<SlashCommand> commands;
    private final PromptFileReader promptFileReader;

    SlashCommandCatalog(List<SlashCommand> commands, PromptFileReader promptFileReader) {
        this.commands = List.copyOf(commands);
        this.promptFileReader = promptFileReader;
    }

    List<SlashCommand> commands() {
        return commands;
    }

    /** The command {@code input} calls, alone or with an argument. */
    Optional<SlashCommand> command(String input) {
        return commands.stream().filter(command -> calls(input, command.name())).findFirst();
    }

    /** The message to send for {@code input} when it calls a prompt file of the session. */
    Optional<String> prompt(ManagedSession session, String input) {
        return promptFileReader.read(session.directories().workingDirectory()).stream()
                .filter(prompt -> calls(input, prompt.name()))
                .findFirst()
                .map(prompt -> prompt.message(input.substring(prompt.name().length()).strip()));
    }

    /** Every name of this catalog in {@code session} with the line that says what it does. */
    Map<String, String> described(ManagedSession session) {
        Map<String, String> described = new LinkedHashMap<>();
        promptFileReader.read(session.directories().workingDirectory())
                .forEach(prompt -> described.put(prompt.name(), prompt.description()));
        commands.forEach(command -> described.put(command.name(), command.usage()));
        return described;
    }

    private static boolean calls(String input, String name) {
        return input.equals(name) || input.startsWith(name + " ");
    }
}
