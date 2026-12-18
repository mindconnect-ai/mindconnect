package ai.mindconnect.workflow.jackson;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.StepData;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.annotation.JsonTypeIdResolver;
import com.fasterxml.jackson.databind.annotation.JsonTypeResolver;

/**
 * Produces a Jackson {@link ObjectMapper} for workflow definitions. Annotations
 * come in through mixins, which keeps {@code mc-workflow} free of Jackson.
 */
public class WorkflowObjectMapperFactory {

    private WorkflowObjectMapperFactory() {}

    /** Pretty-printing enabled. */
    public static ObjectMapper create(JsonMapperFactory json) {
        ObjectMapper mapper = json.create();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        registerMixins(mapper);
        return mapper;
    }

    /** For combining the workflow configuration with a mapper's own settings. */
    public static void registerMixins(ObjectMapper mapper) {
        mapper.addMixIn(StepData.class, StepDataMixin.class);

        mapper.registerModule(SchemaJackson.module());
    }

    /**
     * Stores the step's type id as {@code "type"}, first, so a stored workflow
     * does not depend on class or package names (see {@link StepTypeIdResolver}).
     */
    @JsonTypeInfo(
            use = JsonTypeInfo.Id.CUSTOM,
            include = JsonTypeInfo.As.PROPERTY,
            property = "type")
    @JsonTypeIdResolver(StepTypeIdResolver.class)
    @JsonTypeResolver(StepTypeResolverBuilder.class)
    @JsonIgnoreProperties("type")
    abstract static class StepDataMixin {
    }
}
