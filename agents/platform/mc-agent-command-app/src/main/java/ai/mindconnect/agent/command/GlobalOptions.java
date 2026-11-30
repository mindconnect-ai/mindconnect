package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The options of every command, wherever they stand in the call, and the words left for the command.
 *
 * @param home where the user's files and the data live: {@code --home}, else {@code MC_HOME}, else
 *             {@code ~/.mindconnect}
 * @param lockWait how long to wait for a data directory another process holds
 * @param backgroundWait how long {@code ask} and {@code resume} wait, once their turn has stopped,
 *                       for the work it left running in the session tree; {@code null} for no limit
 */
record GlobalOptions(Path home, boolean json, Duration lockWait, Duration backgroundWait, List<String> rest) {

    static final String HOME_VARIABLE = "MC_HOME";
    static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), ".mindconnect");

    /** @param workingDirectory what a relative {@code --home} is taken from */
    static GlobalOptions read(String[] args, Map<String, String> environment, Path workingDirectory) {
        Path home = environment.containsKey(HOME_VARIABLE) ? Path.of(environment.get(HOME_VARIABLE)) : DEFAULT_HOME;
        boolean json = false;
        Duration lockWait = Duration.ZERO;
        Duration backgroundWait = null;
        List<String> rest = new ArrayList<>();
        Arguments words = new Arguments(List.of(args));
        while (words.hasNext()) {
            String word = words.next("argument");
            switch (word) {
                case "--home" -> home = Path.of(words.next("directory after --home"));
                case "--json" -> json = true;
                case "--wait" -> lockWait = seconds("--wait", words.next("seconds after --wait"));
                case "--background-wait" -> backgroundWait = seconds("--background-wait",
                        words.next("seconds after --background-wait"));
                default -> rest.add(word);
            }
        }
        return new GlobalOptions(workingDirectory.resolve(home).normalize(), json, lockWait, backgroundWait, rest);
    }

    private static Duration seconds(String option, String text) {
        try {
            long seconds = Long.parseLong(text);
            if (seconds >= 0) {
                return Duration.ofSeconds(seconds);
            }
        } catch (NumberFormatException e) {
            // Said below, with what was given.
        }
        throw CommandException.wrongCall(option + " takes a number of seconds, not " + text);
    }
}
