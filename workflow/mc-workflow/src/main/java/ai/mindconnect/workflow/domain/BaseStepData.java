package ai.mindconnect.workflow.domain;

import lombok.Data;

import java.util.Locale;

/**
 * Base for {@link StepData}: derives the type from the class name ("FooData" →
 * "foo"), so subclasses need no explicit type field.
 */
@Data
public abstract class BaseStepData implements StepData {

    private String name;
    private String assignResultToVar;

    @Override
    public String getType() {
        return this.getClass().getSimpleName().replace("Data", "").toLowerCase(Locale.ROOT);
    }

    /** No-op setter so serialization frameworks can round-trip the type field. */
    public void setType(String type) {
    }
}
