package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** The commands of {@code mc}, each with the words that call it and its line of the usage text. */
final class CommandTable {

    /** One command: the words that name it, how its arguments are written, and how they are read. */
    record Entry(List<String> words, String arguments, String description, Function<Arguments, Command> reader) {

        boolean calledBy(List<String> arguments) {
            return arguments.size() >= words.size() && arguments.subList(0, words.size()).equals(words);
        }
    }

    static final List<Entry> ENTRIES = List.of(
            new Entry(List.of("session", "open"), "[--agent NAME] [--dir DIR]",
                    "open a session; prints its id", SessionOpenCommand::read),
            new Entry(List.of("session", "list"), "[--children ID]",
                    "the sessions, newest first; with --children the sessions directly under that one",
                    SessionListCommand::read),
            new Entry(List.of("session", "show"), "<id> [--messages]", "one session and the sessions under it",
                    SessionShowCommand::read),
            new Entry(List.of("session", "fork"), "<id> [--child]",
                    "a new session with everything said so far; prints its id", SessionForkCommand::read),
            new Entry(List.of("session", "rename"), "<id> <title>", "give a session a title", SessionRenameCommand::read),
            new Entry(List.of("session", "delete"), "<id>", "delete a session and the sessions under it",
                    SessionDeleteCommand::read),
            new Entry(List.of("ask"), "<session> <text>",
                    "run a turn until it has ended or waits for an approval or an answer, then until what it"
                            + " left running in the background rests", AskCommand::read),
            new Entry(List.of("resume"), "<session> --approve ID [--always] | --reject ID WHY | --answer ID TEXT ...",
                    "answer what waits in the session or a session under it and run on, as ask",
                    ResumeCommand::read),
            new Entry(List.of("pending"), "<session>", "what waits for an answer", PendingCommand::read),
            new Entry(List.of("cancel"), "<session>", "end the session's unfinished turn", CancelCommand::read),
            new Entry(List.of("agent", "list"), "[--dir DIR]",
                    "the agents a session can run on: project, home, stored, built-in", AgentListCommand::read),
            new Entry(List.of("agent", "show"), "<name> [--dir DIR]", "the agent session open --agent NAME takes",
                    AgentShowCommand::read));

    private CommandTable() {
    }

    static Optional<Entry> find(List<String> arguments) {
        return ENTRIES.stream().filter(entry -> entry.calledBy(arguments)).findFirst();
    }

    static String usage() {
        StringBuilder usage = new StringBuilder("""
                Usage: mc [--home DIR] [--json] [--wait SECONDS] [--background-wait SECONDS] <command> [arguments]

                Commands:
                """);
        for (Entry entry : ENTRIES) {
            usage.append("  mc ").append(String.join(" ", entry.words()))
                    .append(entry.arguments().isEmpty() ? "" : " " + entry.arguments()).append(System.lineSeparator())
                    .append("      ").append(entry.description()).append(System.lineSeparator());
        }
        return usage.append("""
                  mc help
                      this text

                Options:
                  --home DIR      the home: agents, skills, settings.json, llm-configs and the data;
                                  else $MC_HOME, else ~/.mindconnect
                  --json          print one JSON object instead of lines
                  --wait SECONDS  wait for a data directory another process holds
                  --background-wait SECONDS
                                  how long ask and resume wait, once their turn has stopped, for what
                                  it left running (a sub-agent in the background); else no limit

                Exit codes:
                  0   done
                  10  the turn waits for an approval or an answer, or a sub-agent's does (mc resume);
                      mc pending: something waits
                  11  the session still works when --background-wait has passed
                  1   failed: an error, or a turn that failed, was cancelled or ended without an answer
                  2   wrong arguments, or the model is not configured
                  3   the data directory is in use by another process
                  4   not found: session, agent or interruption
                """).toString();
    }
}
