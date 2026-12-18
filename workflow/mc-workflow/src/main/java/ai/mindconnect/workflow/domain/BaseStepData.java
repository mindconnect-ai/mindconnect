package ai.mindconnect.workflow.domain;

import lombok.Data;

import java.util.Locale;

/**
 * Base for {@link StepData}. A subclass that does not declare its type id gets
 * one from its class name ("FooData" → "foo"), which changes when the class is
 * renamed; the built-in steps declare theirs.
 */
@Data
public abstract class BaseStepData implements StepData {

    private String name;
    private String assignResultToVar;

    @Override
    public String getType() {
        return this.getClass().getSimpleName().replace("Data", "").toLowerCase(Locale.ROOT);
    }
}
