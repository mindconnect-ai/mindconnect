package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;

/**
 * The options of every command, wherever they stand in the call, and the words left for the command.
 *
 * @param home where the user's files and the data live: {@code --home}, else {@code MC_HOME}, else
 *             {@code ~/.mindconnect}
 * @param lockWait how long to wait for a data directory another process holds
 * @param backgroundWait how long {@code ask} and {@code resume} wait, once their turn has stopped,
 *                       for the work it left running in the session tree; {@code null} for no limit
 * @param approvalTimeLimit how long an approval waits for an answer: {@code MC_APPROVAL_TIME_LIMIT}, else
 *                          {@link #APPROVAL_TIME_LIMIT}
 */
record GlobalOptions(Path home, boolean json, Duration lockWait, Duration backgroundWait, Duration approvalTimeLimit,
                     List<String> rest) {

    static final String HOME_VARIABLE = "MC_HOME";
    static final String APPROVAL_TIME_LIMIT_VARIABLE = "MC_APPROVAL_TIME_LIMIT";

    /**
     * How long an approval waits by default: long, since the next call of {@code mc} — a person back
     * the next day, a script run once a week — may answer it, and not for ever, since a turn that waits
     * keeps its records and its place in the session's line until it ends.
     */
    static final Duration APPROVAL_TIME_LIMIT = Duration.ofDays(7);

    /** @param workingDirectory what a relative {@code --home} is taken from */
    static GlobalOptions read(String[] args, Map<String, String> environment, Path workingDirectory) {
        Path home = environment.containsKey(HOME_VARIABLE) ? Path.of(environment.get(HOME_VARIABLE)) : SettingsFilePlugin.DEFAULT_HOME;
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
        return new GlobalOptions(workingDirectory.resolve(home).normalize(), json, lockWait, backgroundWait,
                approvalTimeLimit(environment), rest);
    }

    /** As {@code agent.approval.time-limit} is written: {@code 7d}, {@code 12h}, {@code -1s} for no limit. */
    private static Duration approvalTimeLimit(Map<String, String> environment) {
        String text = environment.get(APPROVAL_TIME_LIMIT_VARIABLE);
        if (text == null || text.isBlank()) {
            return APPROVAL_TIME_LIMIT;
        }
        try {
            return PermissionPlugin.APPROVAL_TIME_LIMIT.parser().apply(text);
        } catch (IllegalArgumentException e) {
            throw CommandException.wrongCall(APPROVAL_TIME_LIMIT_VARIABLE + " is '" + text + "': " + e.getMessage());
        }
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
