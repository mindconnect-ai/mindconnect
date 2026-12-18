package ai.mindconnect.agent.plugin.llmtrace.domain;

import ai.mindconnect.agent.EntityId;

/** Identifies one recorded LLM call. */
public record TraceId(String value) implements EntityId {

    public TraceId {
        EntityId.check(value);
    }
    public static TraceId of(String value) {
        return new TraceId(value);
    }

    public static TraceId random() {
        return new TraceId(EntityId.randomValue());
    }

    @Override
    public String toString() {
        return value;
    }
}
