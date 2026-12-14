package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;

import ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration;
import ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agent.starter.workflow.NamespacedWorkflowStoresAutoConfiguration;
import ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration;
import ai.mindconnect.workflow.persistence.pg.WorkflowPostgresAutoConfiguration;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The workflow stores of an installation are the runtime's, on files and in Postgres, under the
 * persistence key and its former one: the session starter exports them before the workflow
 * starter and the workflow area's own configurations are read, so those back off — one bean per
 * port, no second one named {@code workflowDataRepository}. Only bean definitions are looked at:
 * nothing is made, no database is asked.
 */
class WorkflowStoresAreTheRuntimesTest {

    @TempDir
    Path dataDirectory;

    @ParameterizedTest
    @ValueSource(strings = {"mindconnect.unrelated=default", "mindconnect.persistence.kind=file", "mindconnect.persistence=file",
            "mindconnect.persistence.kind=postgres", "mindconnect.persistence=postgres"})
    void the_runtimes_workflow_stores_are_the_only_ones(String persistence) {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(FilePersistenceAutoConfiguration.class,
                        PostgresPersistenceConfig.class, SessionAutoConfiguration.class,
                        NamespacedWorkflowStoresAutoConfiguration.class, WorkflowAdminAutoConfiguration.class,
                        WorkflowPostgresAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.datasource.url=jdbc:postgresql://localhost:1/none", persistence)
                .withBean(LazyInitializationBeanFactoryPostProcessor.class, LazyInitializationBeanFactoryPostProcessor::new)
                .withInitializer(WorkflowStoresAreTheRuntimesTest::withoutStartUpWork)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeanNamesForType(WorkflowDataRepository.class))
                            .containsExactly("workflowDataRepository");
                    assertThat(context.getBeanNamesForType(WorkflowInstanceRepository.class))
                            .containsExactly("workflowInstanceRepository");
                    assertThat(context.getBeanFactory().getBeanDefinition("workflowDataRepository")
                            .getAttribute(RegistryExportRegistrar.EXPORTED)).isEqualTo(Boolean.TRUE);
                    assertThat(context.getBeanFactory().getBeanDefinition("workflowInstanceRepository")
                            .getAttribute(RegistryExportRegistrar.EXPORTED)).isEqualTo(Boolean.TRUE);
                });
    }

    /** What runs once the context is up would build the runtime; the bean definitions are all this asks. */
    private static void withoutStartUpWork(ConfigurableApplicationContext context) {
        context.addBeanFactoryPostProcessor(factory -> {
            for (String name : new String[] {"toolWarmUp", "runtimeWork", "storedSecretRewrite"}) {
                ((BeanDefinitionRegistry) factory).removeBeanDefinition(name);
            }
        });
    }
}
