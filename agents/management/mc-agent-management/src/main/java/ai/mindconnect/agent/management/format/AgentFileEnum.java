package ai.mindconnect.agent.management.format;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * An enum value of an agent file a person wrote: lower snake case is how the documentation spells it, and any
 * case is read. A value that is none of them is an error naming the ones there are, never a silent default.
 */
final class AgentFileEnum {

    private AgentFileEnum() {
    }

    /** @throws IllegalArgumentException for a value that is no constant of {@code type} */
    static <E extends Enum<E>> E parse(Class<E> type, String field, String value) {
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(value.strip())) return constant;
        }
        throw new IllegalArgumentException("'" + value + "' is no " + field + ". There are: "
                + Arrays.stream(type.getEnumConstants()).map(AgentFileEnum::spelled).collect(Collectors.joining(", ")));
    }

    static String spelled(Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }
}
