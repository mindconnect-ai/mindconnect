package ai.mindconnect.agent.command;

import java.util.List;

/** The words of a call after the command's name, read in order by the command. */
final class Arguments {

    private final List<String> words;
    private int next;

    Arguments(List<String> words) {
        this.words = List.copyOf(words);
    }

    boolean hasNext() {
        return next < words.size();
    }

    /** The next word, which the command needs: {@code what} names it in the message when it is missing. */
    String next(String what) {
        if (!hasNext()) {
            throw CommandException.wrongCall("Missing " + what);
        }
        return words.get(next++);
    }

    /** Takes the next word if it is {@code word}. */
    boolean nextIs(String word) {
        if (hasNext() && words.get(next).equals(word)) {
            next++;
            return true;
        }
        return false;
    }

    /** @throws CommandException if a word is left that the command did not read */
    void requireEnd() {
        if (hasNext()) {
            throw CommandException.wrongCall("Unexpected argument: " + words.get(next));
        }
    }

    /** A word the command does not know where it reads options. */
    static CommandException unknown(String word) {
        return CommandException.wrongCall("Unknown option: " + word);
    }
}
