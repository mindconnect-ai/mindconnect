package ai.mindconnect.workflow.dsl.puml.spi;

import ai.mindconnect.workflow.domain.StepData;

import java.util.Map;

/**
 * SPI for adding step types to the PlantUML DSL parser without modifying it,
 * registered via
 * {@code META-INF/services/ai.mindconnect.workflow.dsl.puml.spi.DslStepBuilder}.
 * The first word of a {@code :..;} action block selects the builder.
 */
public interface DslStepBuilder {

    /** The step-type keyword as it appears in the DSL (case-insensitive), e.g. {@code "http"}. */
    String typeName();

    /**
     * @param name  the step name (second token on the first line of the action block)
     * @param props key/value pairs from the property lines inside the action block
     */
    StepData build(String name, Map<String, String> props);
}
