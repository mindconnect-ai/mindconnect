package ai.mindconnect.agent.api.rest.config;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.agent.AgentApiService;
import ai.mindconnect.agent.api.service.agent.AgentEditingService;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigTestService;
import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.session.attachment.SessionFileCleanup;
import ai.mindconnect.agent.api.service.session.attachment.SessionFileIngestionService;
import ai.mindconnect.agent.api.service.transcription.TranscriptionApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreEditingService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreIngestionService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Makes the services behind the endpoints of the REST API, the chat and the admin screens. Vector stores, the
 * workflow engine and the LLM gateways are optional in a host application: the services ask the runtime for them
 * at each use.
 */
@Configuration
public class ApiServiceConfig {

    /** Where uploads are spooled that have no other place. */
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
    ReadableFileService readableFileService(FileStore fileStore) {
        return new ReadableFileService(fileStore);
    }

    @Bean
    FileApiService fileApiService(FileStore fileStore, ReadableFileService readableFileService) {
        return new FileApiService(fileStore, readableFileService);
    }

    @Bean
    SessionApiService sessionApiService(SessionAccess sessionAccess, CallerAccess callerAccess,
                                        ReadableFileService readableFileService) {
        return new SessionApiService(sessionAccess, callerAccess, readableFileService);
    }

    @Bean
    RunningTurnApiService runningTurnApiService(SessionAccess sessionAccess) {
        return new RunningTurnApiService(sessionAccess);
    }

    @Bean
    SessionDirectoryApiService sessionDirectoryApiService(SessionAccess sessionAccess, CallerAccess callerAccess) {
        return new SessionDirectoryApiService(sessionAccess, callerAccess);
    }

    @Bean
    LlmConfigTestService llmConfigTestService(DefaultLlmChatGateway chatGateway, ManagementRuntime runtime) {
        return new LlmConfigTestService(chatGateway, runtime);
    }

    @Bean
    LlmConfigApiService llmConfigApiService(LlmConfigService llmConfigService, LlmConfigTestService tester) {
        return new LlmConfigApiService(llmConfigService, tester);
    }

    /** The host's own workflow store is asked only where the runtime holds none. */
    @Bean
    IngestionWorkflowService ingestionWorkflowService(ManagementRuntime runtime,
                                                        ObjectProvider<WorkflowDataRepository> hostWorkflowStore) {
        return new IngestionWorkflowService(runtime, Optional.ofNullable(hostWorkflowStore.getIfAvailable()));
    }

    /** The application's own reader of documents, where it has one, is asked before the ones on the class path. */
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
    VectorStoreApiService vectorStoreApiService(ManagementRuntime runtime, VectorStoreEditingService editing,
                                                VectorStoreContentService content, VectorStoreIngestionService ingestion) {
        return new VectorStoreApiService(runtime, editing, content, ingestion);
    }

    @Bean
    SessionFileIngestionService sessionFileIngestionService(FileStore fileStore, IngestionWorkflowService ingestionWorkflow,
                                                            VectorStoreUploadSpool spool) {
        return new SessionFileIngestionService(fileStore, ingestionWorkflow, spool);
    }

    @Bean
    SessionChatStoreService sessionChatStoreService(ManagementRuntime runtime, VectorStoreUploadSpool spool) {
        return new SessionChatStoreService(runtime, spool);
    }

    @Bean
    SessionAttachmentService sessionAttachmentService(FileStore fileStore, ManagementRuntime runtime,
                                                SessionFileIngestionService ingestion, SessionChatStoreService chatStore) {
        return new SessionAttachmentService(fileStore, runtime, ingestion, chatStore);
    }

    @Bean
    SessionFileApiService sessionFileApiService(SessionAccess sessionAccess, SessionAttachmentService attachments,
                                                SessionChatStoreService chatStore,
                                                ReadableFileService readableFileService) {
        return new SessionFileApiService(sessionAccess, attachments, chatStore, readableFileService);
    }

    @Bean
    SessionFileCleanup sessionFileCleanup(ManagementRuntime runtime, VectorStoreUploadSpool spool) {
        return new SessionFileCleanup(runtime, spool);
    }

    /** {@link TranscriptionApiService#start} registers the queue's worker once the service is made. */
    @Bean(initMethod = "start")
    TranscriptionApiService transcriptionApiService(TaskQueue queue, FileStore fileStore, ManagementRuntime runtime,
                                                    ObjectMapper objectMapper) {
        return new TranscriptionApiService(queue, fileStore, runtime, objectMapper);
    }
}
