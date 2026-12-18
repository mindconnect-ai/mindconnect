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
 * containing the fully-qualified class name of its configurer. Configurers need
 * a public no-arg constructor because {@link java.util.ServiceLoader}
 * instantiates them reflectively.
 */
public interface WorkflowConfigurer {

    /** Called once per {@link WorkflowContextFactory} during SPI-based setup. */
    void configure(WorkflowContextFactory factory);
}
