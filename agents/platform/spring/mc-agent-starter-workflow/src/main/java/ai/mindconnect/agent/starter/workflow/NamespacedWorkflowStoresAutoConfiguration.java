package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.workflow.persistence.file.FileWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.file.FileWorkflowInstanceRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.function.Supplier;

/**
 * Workflows live in a namespace like everything else of the agents area. The
 * workflow area itself is namespace-free — its adapters ask a neutral
 * partition per call, its auto-configurations fix one partition per process —
 * so this configuration, on the agents side, hands out stores whose partition
 * is the namespace the host's {@link ScopeSupplier} names per call. It runs
 * ahead of the workflow area's own configurations, whose beans then back off.
 *
 * <p>The same seam carries the request into a workflow run, on the request
 * thread or the one the run is streamed from: the admin UI asks for a
 * {@code RunThreadContext} and this configuration binds the run's thread to the
 * request's scope — its namespace and its user, whom the run's steps act for.
 */
@AutoConfiguration(
        afterName = {
                "ai.mindconnect.agent.starter.namespace.NamespaceAutoConfiguration",
                "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
                "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig"},
        beforeName = {
                "ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration",
                "ai.mindconnect.workflow.persistence.pg.WorkflowPostgresAutoConfiguration"})
@ConditionalOnBean(ScopeSupplier.class)
public class NamespacedWorkflowStoresAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(WorkflowDataRepository.class)
    @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "file", matchIfMissing = true)
    WorkflowDataRepository namespacedWorkflowDataRepository(@Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                  ScopeSupplier scope, JsonMapperFactory json) {
        return new FileWorkflowDataRepository(Path.of(baseDir), partition(scope), json);
    }

    @Bean
    @ConditionalOnMissingBean(WorkflowInstanceRepository.class)
    @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "file", matchIfMissing = true)
    WorkflowInstanceRepository namespacedWorkflowInstanceRepository(@Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                          ScopeSupplier scope, JsonMapperFactory json) {
        return new FileWorkflowInstanceRepository(Path.of(baseDir), partition(scope), json);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.workflow.persistence.pg.PgWorkflowDataRepository")
    @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "postgres")
    static class Postgres {

        /** What the file store kept under {@code mindconnect.data.base-dir} is imported once for every namespace found there. */
        @Bean
        @ConditionalOnMissingBean(WorkflowDataRepository.class)
        WorkflowDataRepository namespacedWorkflowDataRepository(DataSource dataSource, ScopeSupplier scope,
                                                                @Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                                JsonMapperFactory json) {
            return new ai.mindconnect.workflow.persistence.pg.PgWorkflowRepositoryFactory(
                    ai.mindconnect.jdbc.Sql.of(dataSource), partition(scope), Path.of(baseDir), json)
                    .workflowDataRepository();
        }

        @Bean
        @ConditionalOnMissingBean(WorkflowInstanceRepository.class)
        WorkflowInstanceRepository namespacedWorkflowInstanceRepository(DataSource dataSource, ScopeSupplier scope,
                                                                        @Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                                        JsonMapperFactory json) {
            return new ai.mindconnect.workflow.persistence.pg.PgWorkflowRepositoryFactory(
                    ai.mindconnect.jdbc.Sql.of(dataSource), partition(scope), Path.of(baseDir), json)
                    .workflowInstanceRepository();
        }
    }

    /** The namespace of the current call, as the workflow area's neutral partition. */
    private static Supplier<String> partition(ScopeSupplier scope) {
        return () -> scope.namespace().value();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.workflow.admin.run.RunThreadContext")
    static class AdminRuns {

        /**
         * The admin's runs resolve {@code ${env.X}} through the host's {@link EnvVarResolver} — on a
         * server the user's, the namespace's and the process's variables — like the LLM gateways do.
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.service.WorkflowAdminService workflowAdminService(
                WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                ObjectProvider<EnvVarResolver> environment, JsonMapperFactory json) {
            EnvVarResolver envVarResolver = environment.getIfAvailable(EnvVarResolver::system);
            return new ai.mindconnect.workflow.admin.service.WorkflowAdminService(store, workflowInstanceRepository,
                    envVarResolver.shared()::asMap, json);
        }

        /**
         * A run started from the admin screens or the REST API works in the namespace of the
         * request that started it, its thread bound to the request's scope; its tool and agent
         * steps act for the request's user — their mail, their connections — not for the
         * workflow user, who has none ({@link WorkflowCaller} reads the user from that scope).
         * A request without a user starts a run on nobody's behalf, as before.
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.run.RunThreadContext workflowRunThreadContext(ScopeSupplier scope) {
            return body -> scope instanceof ThreadBoundScopeSupplier threadBound && threadBound.isBound()
                    ? threadBound.wrap(body) : body;
        }
    }
}
