package ai.mindconnect.agent.session.port.out;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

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
     * cut again when the counter changes. By default the class; for a lambda the class that defines it,
     * for a JDK proxy ({@link Proxy}) the interfaces it stands for — not the generated class, whose
     * number changes from run to run. That default cannot tell two lambdas of one class or two proxies
     * apart: a counter that can count in more than one way — an encoding, a model, a setting — must
     * override this and name the way it counts.
     */
    default String name() {
        Class<?> type = getClass();
        if (Proxy.isProxyClass(type)) {
            return "proxy:" + Arrays.stream(type.getInterfaces()).map(Class::getName).collect(Collectors.joining(","));
        }
        String name = type.getName();
        int lambda = name.indexOf("$$Lambda");
        return lambda < 0 ? name : name.substring(0, lambda);
    }

    default int count(List<TurnMessage> messages) {
        return messages.stream().mapToInt(each -> count(each.text())).sum();
    }
}
