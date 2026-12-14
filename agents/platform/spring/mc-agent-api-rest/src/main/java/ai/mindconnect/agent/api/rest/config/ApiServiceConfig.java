package ai.mindconnect.agent.api.rest.config;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.agent.AgentApiService;
import ai.mindconnect.agent.api.service.agent.AgentEditingService;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigTestService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreIngestionService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Makes the services behind the agent, file, LLM and vector store endpoints of the REST API, which the admin screens
 * share in part; the sessions' are {@link SessionServiceConfig}'s. Vector stores, the workflow engine and the LLM
 * gateways are optional in a host application: the services ask the runtime for them at each use.
 */
@Configuration
public class ApiServiceConfig {

    private static final String TOOLS_BASE_DIR = "${mindconnect.tools.base-dir:#{systemProperties['user.home']}}";

    @Bean
    AgentEditingService agentEditingService(ManagementRuntime runtime, PluginRegistry registry) {
        return new AgentEditingService(runtime, () -> PluginTool.offeredNames(registry));
    }

    @Bean
    AgentApiService agentApiService(AgentEditingService agentEditingService, ObjectMapper json) {
        return new AgentApiService(agentEditingService, json);
    }

    @Bean
    ReadableFileService readableFileService(FileStore fileStore, LocalManagementRuntime runtime) {
        return new ReadableFileService(fileStore, runtime.scopeSupplier());
    }

    @Bean
    FileApiService fileApiService(FileStore fileStore, ReadableFileService readableFileService) {
        return new FileApiService(fileStore, readableFileService);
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
    VectorStoreIngestionService vectorStoreIngestionService(ManagementRuntime runtime, FileStore fileStore,
                                                            VectorStoreUploadSpool spool,
                                                            ObjectProvider<DocumentTextReader> documentReader,
                                                            IngestionWorkflowService ingestionWorkflow) {
        return new VectorStoreIngestionService(runtime, fileStore, spool,
                Optional.ofNullable(documentReader.getIfAvailable()), ingestionWorkflow);
    }

    @Bean
    VectorStoreUploadSpool vectorStoreUploadSpool(@Value(TOOLS_BASE_DIR) String toolsBaseDir) {
        return new VectorStoreUploadSpool(toolsBaseDir);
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
        return new VectorStoreApiService(runtime, editing, content, ingestion, runtime.scopeSupplier());
    }
}
