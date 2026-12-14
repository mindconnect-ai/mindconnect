package ai.mindconnect.agent.api.rest.config;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.agent.AgentApiService;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Makes the services behind the agent, file, LLM and vector store endpoints of the REST API, which the admin screens
 * share in part; the sessions' are {@link SessionServiceConfig}'s. Vector stores, the workflow engine and the LLM
 * gateways are optional in a host application: the services ask the runtime for them at each use.
 */
@Configuration
public class ApiServiceConfig {

    @Bean
    AgentApiService agentApiService(ManagementRuntime runtime, ObjectMapper json) {
        return new AgentApiService(runtime, json);
    }

    @Bean
    FileApiService fileApiService(FileStore fileStore, LocalManagementRuntime runtime) {
        return new FileApiService(fileStore, runtime.scopeSupplier());
    }

    @Bean
    LlmConfigApiService llmConfigApiService(LlmConfigService llmConfigService, ManagementRuntime runtime) {
        return new LlmConfigApiService(llmConfigService, runtime);
    }

    @Bean
    IngestionWorkflowService ingestionWorkflowService(ManagementRuntime runtime,
                                                        ObjectProvider<WorkflowDataRepository> hostWorkflowStore) {
        return new IngestionWorkflowService(runtime, Optional.ofNullable(hostWorkflowStore.getIfAvailable()));
    }

    @Bean
    Plugin ingestionWorkflowPlugin(ObjectProvider<IngestionWorkflowService> ingestionWorkflow) {
        return Plugin.of("ingestion-workflow", into -> into.provide(IngestionWorkflow.class, ingestionWorkflow::getObject));
    }

    @Bean
    VectorStoreContentService vectorStoreContentService(ManagementRuntime runtime) {
        return new VectorStoreContentService(runtime);
    }

    @Bean
    VectorStoreApiService vectorStoreApiService(LocalManagementRuntime runtime, VectorStoreContentService content) {
        return new VectorStoreApiService(runtime, content);
    }
}
