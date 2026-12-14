package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import javax.sql.DataSource;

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
import ai.mindconnect.agent.starter.workflow.NamespacedWorkflowStoresAutoConfiguration;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.persistence.pg.WorkflowPostgresAutoConfiguration;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The workflow stores of an installation are the runtime's, on files and in Postgres, under the
 * persistence key and its former one: where the session starter made a plugin registry, the workflow
 * area's own configurations make no store and no pool, and the one admin service is the workflow
 * starter's. Without the runtime they make theirs. Only bean definitions are looked at: nothing is
 * made, no database is asked.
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
                    assertThat(context.getBeanNamesForType(WorkflowDataRepository.class)).isEmpty();
                    assertThat(context.getBeanNamesForType(WorkflowInstanceRepository.class)).isEmpty();
                    assertThat(context.getBeanNamesForType(WorkflowAdminService.class)).hasSize(1);
                    assertThat(context.getBeanFactory().getBeanDefinition("workflowAdminService")
                            .getResourceDescription()).contains(NamespacedWorkflowStoresAutoConfiguration.class.getSimpleName());
                    assertThat(context.getBeanNamesForType(DataSource.class)).as("the runtime's pool alone")
                            .containsExactly(persistence.endsWith("postgres") ? new String[] {"mindconnectDataSource"}
                                    : new String[0]);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"mindconnect.persistence.kind=file", "mindconnect.persistence.kind=postgres"})
    void without_the_runtime_the_workflow_area_makes_its_own_stores(String persistence) {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WorkflowAdminAutoConfiguration.class,
                        WorkflowPostgresAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.postgres.url=jdbc:postgresql://localhost:1/none", persistence)
                .withBean(LazyInitializationBeanFactoryPostProcessor.class, LazyInitializationBeanFactoryPostProcessor::new)
                .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeanNamesForType(WorkflowDataRepository.class))
                            .containsExactly("workflowDataRepository");
                    assertThat(context.getBeanNamesForType(WorkflowInstanceRepository.class))
                            .containsExactly("workflowInstanceRepository");
                    assertThat(context.getBeanNamesForType(DataSource.class))
                            .hasSize(persistence.endsWith("postgres") ? 1 : 0);
                });
    }

    /** What runs once the context is up would build the runtime; the bean definitions are all this asks. */
    private static void withoutStartUpWork(ConfigurableApplicationContext context) {
        context.addBeanFactoryPostProcessor(
                factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("runtimeStart"));
    }
}
