package ai.mindconnect.workflow.execution;

/**
 * SPI for contributing configuration to a {@link WorkflowContextFactory}.
 *
 * <p>Implementations are discovered via {@link java.util.ServiceLoader} when
 * {@code mc-workflow-spi-lookup} is on the classpath.  Each module that wants
 * to auto-register its step types or expression resolvers ships a file:
 * <pre>
 *   META-INF/services/ai.mindconnect.workflow.execution.WorkflowConfigurer
 * </pre>
 * containing the fully-qualified class name of its configurer.
 *
 * <p>Step modules implement {@link #configure} by registering against
 * {@code factory.getStepInstanceFactory()}:
 * <pre>
 *   factory.getStepInstanceFactory().register(MyData.class, MyStep::new);
 * </pre>
 *
 * <p>Expression-resolver modules append their resolver to the factory's
 * {@link CompositeExpressionResolver}:
 * <pre>
 *   factory.getExpressionResolver().add(new MyResolver());
 * </pre>
 *
 * <p>Configurers must have a public no-arg constructor — {@link java.util.ServiceLoader}
 * instantiates them reflectively.
 */
public interface WorkflowConfigurer {

    /**
     * Applies this module's contributions to {@code factory}.
     * Called once per {@link WorkflowContextFactory} during SPI-based setup.
     */
    void configure(WorkflowContextFactory factory);
}
