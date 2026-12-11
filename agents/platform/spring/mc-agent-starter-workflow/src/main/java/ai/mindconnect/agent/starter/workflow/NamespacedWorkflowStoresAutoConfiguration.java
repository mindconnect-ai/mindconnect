package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Workflows live in a namespace like everything else of the agents area. The
 * workflow area itself is namespace-free, so this configuration hands out stores
 * whose partition is the namespace the host's {@link ScopeSupplier} names per
 * call, and binds a run's thread to the scope of the request that started it.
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
    @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
    WorkflowDataRepository namespacedWorkflowDataRepository(@Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                  ScopeSupplier scope, JsonMapperFactory json) {
        return new FileWorkflowDataRepository(Path.of(baseDir), partition(scope), json);
    }

    @Bean
    @ConditionalOnMissingBean(WorkflowInstanceRepository.class)
    @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
    WorkflowInstanceRepository namespacedWorkflowInstanceRepository(@Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                          ScopeSupplier scope, JsonMapperFactory json) {
        return new FileWorkflowInstanceRepository(Path.of(baseDir), partition(scope), json);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.workflow.persistence.pg.PgWorkflowDataRepository")
    @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'postgres'")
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
         * server the user's, the namespace's and the process's variables — like the LLM gateways do; and
         * start a stored workflow where the caller may use it ({@link AccessRunCheck}).
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.service.WorkflowAdminService workflowAdminService(
                WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                ObjectProvider<EnvVarResolver> environment, ObjectProvider<PluginRegistry> registry,
                JsonMapperFactory json) {
            EnvVarResolver envVarResolver = environment.getIfAvailable(EnvVarResolver::system);
            return new ai.mindconnect.workflow.admin.service.WorkflowAdminService(store, workflowInstanceRepository,
                    envVarResolver.shared()::asMap, new AccessRunCheck(
                            () -> Optional.ofNullable(registry.getIfAvailable())
                                    .flatMap(found -> found.find(AccessGuard.class)),
                            () -> Optional.ofNullable(registry.getIfAvailable())
                                    .flatMap(found -> found.find(ScopeSupplier.class))
                                    .flatMap(scope -> scope.get().userIfAny())), json);
        }

        /**
         * A run works in the namespace of the request that started it, its thread bound to the
         * request's scope, so its tool and agent steps act for the request's user (their mail,
         * their connections), not for the workflow user, who has none.
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.run.RunThreadContext workflowRunThreadContext(ScopeSupplier scope) {
            return body -> scope instanceof ThreadBoundScopeSupplier threadBound && threadBound.isBound()
                    ? threadBound.wrap(body) : body;
        }
    }
}
