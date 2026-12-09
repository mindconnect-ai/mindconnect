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

    default int count(List<TurnMessage> messages) {
        return messages.stream().mapToInt(each -> count(each.text())).sum();
    }
}
