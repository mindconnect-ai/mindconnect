package ai.mindconnect.agent.session.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.TurnMessage;

/**
 * How much of the model's context a text takes. An interface here because
 * memory, tool results, guards and chunking all need the same answer, and how
 * exact it is — an estimate, a real tokenizer — is a choice of the assembly.
 */
public interface TokenCounter {

    /**
     * Counts by a rule of thumb, four characters to one token. Wrong by a margin
     * for every model and good enough to decide when a history has to be
     * shortened or where a chunk ends; an assembly that needs the real number
     * provides a tokenizer ({@code mc-agent-plugin-jtokkit}). The session level's
     * default, and what a user of the counter falls back to where none is provided.
     */
    TokenCounter ESTIMATE = text -> text == null ? 0 : (text.length() + 3) / 4;

    int count(String text);

    /**
     * Which counter this is, the same from run to run: what a chunk's version names, so that a text is
     * cut again when the counter changes. By default the class — for a lambda the class that defines it;
     * a counter that can count in more than one way names the way it counts, such as its encoding.
     */
    default String name() {
        String type = getClass().getName();
        int lambda = type.indexOf("$$Lambda");
        return lambda < 0 ? type : type.substring(0, lambda);
    }

    default int count(List<TurnMessage> messages) {
        return messages.stream().mapToInt(each -> count(each.text())).sum();
    }
}
