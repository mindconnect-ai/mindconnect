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
 */
record GlobalOptions(Path home, boolean json, Duration lockWait, List<String> rest) {

    static final String HOME_VARIABLE = "MC_HOME";
    static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), ".mindconnect");

    /** @param workingDirectory what a relative {@code --home} is taken from */
    static GlobalOptions read(String[] args, Map<String, String> environment, Path workingDirectory) {
        Path home = environment.containsKey(HOME_VARIABLE) ? Path.of(environment.get(HOME_VARIABLE)) : DEFAULT_HOME;
        boolean json = false;
        Duration lockWait = Duration.ZERO;
        List<String> rest = new ArrayList<>();
        Arguments words = new Arguments(List.of(args));
        while (words.hasNext()) {
            String word = words.next("argument");
            switch (word) {
                case "--home" -> home = Path.of(words.next("directory after --home"));
                case "--json" -> json = true;
                case "--wait" -> lockWait = seconds(words.next("seconds after --wait"));
                default -> rest.add(word);
            }
        }
        return new GlobalOptions(workingDirectory.resolve(home).normalize(), json, lockWait, rest);
    }

    private static Duration seconds(String text) {
        try {
            long seconds = Long.parseLong(text);
            if (seconds >= 0) {
                return Duration.ofSeconds(seconds);
            }
        } catch (NumberFormatException e) {
            // Said below, with what was given.
        }
        throw CommandException.wrongCall("--wait takes a number of seconds, not " + text);
    }
}
