package ai.mindconnect.agent.api.rest.config;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.agent.AgentApiService;
import ai.mindconnect.agent.api.service.agent.AgentEditingService;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigTestService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreIngestionService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.attachment.VectorStoreUploadSpool;
import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Makes the services behind the agent, file, LLM and vector store endpoints of the REST API, which the admin screens
 * share in part; the sessions' are {@link SessionServiceConfig}'s. Vector stores, the workflow engine and the LLM
 * gateways are optional in a host application: the services ask the runtime for them at each use.
 */
@Configuration
public class ApiServiceConfig {

    @Bean
    AgentEditingService agentEditingService(ManagementRuntime runtime, PluginRegistry registry) {
        return new AgentEditingService(runtime, () -> PluginTool.offeredNames(registry));
    }

    @Bean
    AgentApiService agentApiService(AgentEditingService agentEditingService, ObjectMapper json) {
        return new AgentApiService(agentEditingService, json);
    }

    @Bean
    FileApiService fileApiService(FileStore fileStore, LocalManagementRuntime runtime) {
        return new FileApiService(fileStore, runtime.scopeSupplier());
    }

    @Bean
    LlmConfigTestService llmConfigTestService(DefaultLlmChatGateway chatGateway, ManagementRuntime runtime) {
        return new LlmConfigTestService(chatGateway, runtime);
    }

    @Bean
    LlmConfigApiService llmConfigApiService(LlmConfigService llmConfigService, LlmConfigTestService tester) {
        return new LlmConfigApiService(llmConfigService, tester);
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
    VectorStoreIngestionService vectorStoreIngestionService(ManagementRuntime runtime, FileStore fileStore,
                                                            VectorStoreUploadSpool spool,
                                                            ObjectProvider<DocumentTextReader> documentReader,
                                                            IngestionWorkflowService ingestionWorkflow) {
        return new VectorStoreIngestionService(runtime, fileStore, spool,
                Optional.ofNullable(documentReader.getIfAvailable()), ingestionWorkflow);
    }

    @Bean
    VectorStoreUploadSpool vectorStoreUploadSpool(PluginRegistry registry) {
        return VectorStoreUploadSpool.of(registry);
    }

    @Bean
    VectorStoreEditingService vectorStoreEditingService(ManagementRuntime runtime) {
        return new VectorStoreEditingService(runtime);
    }

    @Bean
    VectorStoreContentService vectorStoreContentService(ManagementRuntime runtime) {
        return new VectorStoreContentService(runtime);
    }

    @Bean
    VectorStoreApiService vectorStoreApiService(LocalManagementRuntime runtime, VectorStoreEditingService editing,
                                                VectorStoreContentService content, VectorStoreIngestionService ingestion) {
        return new VectorStoreApiService(runtime, editing, content, ingestion);
    }
}
