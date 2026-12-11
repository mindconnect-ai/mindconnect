package ai.mindconnect.agentrest.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.starter.session.AccessCheckedWorkflowRepository;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A store's ingestion workflow runs for whoever may write into the store: the template that names it is the
 * authority, so a caller who may not read the workflow still ingests through it.
 */
class IngestionWorkflowExecutionTest {

    @TempDir
    Path instances;

    /** Nobody reads a workflow. */
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !(what instanceof AccessResource.Workflow);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        }
    };

    @Test
    void a_caller_who_may_not_read_the_ingestion_workflow_still_ingests_through_it() {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        WorkflowDataRepository stored = new InMemoryWorkflowRepositoryFactory(instances, () -> "local", mappers)
                .workflowDataRepository();
        WorkflowData ingest = new WorkflowData();
        ingest.setName("ingest");
        stored.save("ingest", ingest);
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(JsonMapperFactory.class, () -> mappers);
        registry.provide(WorkflowDataRepository.class, () -> stored);
        registry.provide(AccessGuard.class, () -> guard);
        // The host hands out the checked store, as the session starter exports it.
        WorkflowDataRepository checked = AccessCheckedWorkflowRepository.of(registry);
        var beans = new StaticListableBeanFactory();
        beans.addBean("workflowDataRepository", checked);
        IngestionWorkflowExecution execution = new IngestionWorkflowExecution(
                beans.getBeanProvider(WorkflowDataRepository.class), beans.getBeanProvider(EnvVarResolver.class),
                registry);

        assertThat(checked.findById("ingest")).as("not there for the caller").isEmpty();
        assertThat(execution.workflow("ingest").getName()).isEqualTo("ingest");
        assertThat(execution.run("ingest", Map.of())).isEqualTo("ingested");
        assertThatThrownBy(() -> execution.workflow("none")).isInstanceOf(IllegalStateException.class)
                .hasMessage("Ingestion workflow 'none' not found");
    }

    @Test
    void without_a_workflow_engine_nothing_is_configured() {
        var beans = new StaticListableBeanFactory();
        IngestionWorkflowExecution execution = new IngestionWorkflowExecution(
                beans.getBeanProvider(WorkflowDataRepository.class), beans.getBeanProvider(EnvVarResolver.class),
                new DefaultPluginRegistry());

        assertThatThrownBy(() -> execution.workflow("ingest")).isInstanceOf(NotConfiguredException.class);
    }
}
