package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.execution.CompositeExpressionResolver;
import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link WorkflowConfigurer} that adds {@code json:} expressions by appending a
 * {@link JsonExpressionResolver} to the factory's {@link CompositeExpressionResolver}.
 *
 * <p>It is not found by the {@link java.util.ServiceLoader}: it needs the
 * installation's {@link JsonMapperFactory}, which a configurer the loader
 * instantiates cannot be given. {@code SpiWorkflowContextFactory} applies it
 * with the factory its caller hands in.
 */
public class JsonWorkflowConfigurer implements WorkflowConfigurer {

    private final JsonMapperFactory json;

    public JsonWorkflowConfigurer(JsonMapperFactory json) {
        this.json = json;
    }

    @Override
    public void configure(WorkflowContextFactory factory) {
        ObjectMapper mapper = WorkflowObjectMapperFactory.create(json);
        JsonExpressionResolver jsonResolver = new JsonExpressionResolver(mapper);

        CompositeExpressionResolver existing = factory.getExpressionResolver();
        existing.add(jsonResolver);

        var serializer = new JacksonWorkflowSerializer(mapper);
        factory.setJsonMapper(new JacksonJsonMapper(mapper));
        factory.setWorkflowDefinitionRegistry(
                new JacksonWorkflowDefinitionRegistry(serializer));


    }
}
