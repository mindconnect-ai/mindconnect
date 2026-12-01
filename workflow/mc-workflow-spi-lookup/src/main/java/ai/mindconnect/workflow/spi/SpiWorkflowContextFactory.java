package ai.mindconnect.workflow.spi;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.execution.DefaultWorkflowContextFactory;
import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.workflow.jackson.JsonWorkflowConfigurer;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Creates a {@link WorkflowContextFactory} pre-configured by all
 * {@link WorkflowConfigurer} implementations found on the classpath via
 * {@link ServiceLoader}, so adding a module to the classpath is all the wiring
 * needed. The JSON support ({@link JsonWorkflowConfigurer}) is applied after them
 * with the caller's {@link JsonMapperFactory}, which the loader could not hand it.
 *
 * <pre>{@code
 * WorkflowContextFactory factory = SpiWorkflowContextFactory.create(json);
 * WorkflowExecutorService service = new WorkflowExecutorService(factory);
 * }</pre>
 */
public final class SpiWorkflowContextFactory {

    private SpiWorkflowContextFactory() {}

    /**
     * Discovers the configurers from the current thread's context classloader.
     *
     * @param json the installation's mapper factory, for the JSON support
     */
    public static WorkflowContextFactory create(JsonMapperFactory json) {
        return create(Thread.currentThread().getContextClassLoader(), json);
    }

    /**
     * @param classLoader the classloader to use for service discovery
     * @param json        the installation's mapper factory, for the JSON support
     */
    public static WorkflowContextFactory create(ClassLoader classLoader, JsonMapperFactory json) {
        WorkflowContextFactory factory = new DefaultWorkflowContextFactory();

        ServiceLoader.load(WorkflowConfigurer.class, classLoader)
                .forEach(configurer -> configurer.configure(factory));
        new JsonWorkflowConfigurer(json).configure(factory);

        return factory;
    }

    /** The configurers {@link #create(JsonMapperFactory)} would find, for diagnostics and tests. */
    public static List<WorkflowConfigurer> discoverConfigurers() {
        return discoverConfigurers(Thread.currentThread().getContextClassLoader());
    }

    public static List<WorkflowConfigurer> discoverConfigurers(ClassLoader classLoader) {
        List<WorkflowConfigurer> found = new ArrayList<>();
        ServiceLoader.load(WorkflowConfigurer.class, classLoader).forEach(found::add);
        return found;
    }
}
