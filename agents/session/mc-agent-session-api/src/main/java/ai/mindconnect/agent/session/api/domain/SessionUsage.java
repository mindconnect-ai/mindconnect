package ai.mindconnect.agent.session.api.domain;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;

/**
 * What the model calls of one or more sessions used: in all, and per model and day — what a price
 * applies to, since a session may change its model between turns, a sub-agent runs on its own, and a
 * price holds for a period. Counted from the messages, each of which carries the usage of the model
 * call that produced it.
 *
 * @param total   every call counted here
 * @param byModel the same calls per model and UTC day, in the order they were first made
 */
public record SessionUsage(Usage total, List<ModelUsage> byModel) {

    /** Nothing used. */
    public static final SessionUsage NONE = new SessionUsage(Usage.ZERO, List.of());

    /**
     * What the calls of one model on one day used.
     *
     * @param llmConfigName the model configuration the calls were routed by; {@code null} where the
     *                      messages do not say — written before they named their model, or by a
     *                      model gateway that names none
     * @param modelName     the model the provider was asked for; {@code null} where not named
     * @param day           the UTC day the messages were stored; {@code null} for a store that notes
     *                      no time
     */
    public record ModelUsage(String llmConfigName, String modelName, LocalDate day, Usage usage) {
    }

    public SessionUsage {
        byModel = List.copyOf(byModel);
    }

    /** The usage of the model calls among {@code messages}; a message without usage adds nothing. */
    public static SessionUsage of(List<StoredMessage> messages) {
        SessionUsage counted = NONE;
        for (StoredMessage stored : messages) {
            TurnMessage message = stored.message();
            if (message.usage().isPresent()) {
                LocalDate day = stored.storedAt() == null ? null
                        : stored.storedAt().atOffset(ZoneOffset.UTC).toLocalDate();
                counted = counted.plus(new SessionUsage(message.usage().get(), List.of(new ModelUsage(
                        message.llmConfigName().orElse(null), message.modelName().orElse(null), day,
                        message.usage().get()))));
            }
        }
        return counted;
    }

    /** Both counted together; a model and day both have is one entry. */
    public SessionUsage plus(SessionUsage other) {
        Map<List<Object>, ModelUsage> merged = new LinkedHashMap<>();
        List<ModelUsage> all = new ArrayList<>(byModel);
        all.addAll(other.byModel);
        for (ModelUsage entry : all) {
            merged.merge(Arrays.asList(entry.llmConfigName(), entry.modelName(), entry.day()), entry, (first, second) -> new ModelUsage(first.llmConfigName(), first.modelName(),
                    first.day(), first.usage().plus(second.usage())));
        }
        return new SessionUsage(total.plus(other.total), List.copyOf(merged.values()));
    }
}
