package ai.mindconnect.agent.cli;

import java.util.List;

import org.jline.reader.Candidate;
import org.jline.reader.Completer;
import org.jline.reader.LineReader;
import org.jline.reader.ParsedLine;

/**
 * Offers the commands at the tab key, and only where a command can stand: as the first word of a
 * line that begins with a slash. A message, an answer or a path is never completed to a command.
 */
final class SlashCommandCompleter implements Completer {

    private final List<String> commands;

    SlashCommandCompleter(List<String> commands) {
        this.commands = commands;
    }

    @Override
    public void complete(LineReader reader, ParsedLine line, List<Candidate> candidates) {
        if (line.wordIndex() == 0 && line.word().startsWith("/")) {
            commands.forEach(command -> candidates.add(new Candidate(command)));
        }
    }
}
