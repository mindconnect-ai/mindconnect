package ai.mindconnect.agent.api.rest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.api.service.session.RunningTurnApiService;
import ai.mindconnect.agent.api.service.session.SessionApiService;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.api.service.session.attachment.SessionFileCleanup;
import ai.mindconnect.agent.api.service.session.attachment.SessionFileIngestionService;
import ai.mindconnect.agent.api.service.transcription.TranscriptionApiService;
import ai.mindconnect.agent.api.service.vectorstore.IngestionWorkflowService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreUploadSpool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * Makes the services behind the session, session file and transcription endpoints of the REST API, each acting for
 * whoever the request filter bound on the thread; the chat shares the attachment services.
 */
@Configuration
public class SessionServiceConfig {

    @Bean
    SessionApiService sessionApiService(LocalManagementRuntime runtime, ReadableFileService readableFileService) {
        return new SessionApiService(runtime, runtime.scopeSupplier(), readableFileService);
    }

    @Bean
    RunningTurnApiService runningTurnApiService(ManagementRuntime runtime) {
        return new RunningTurnApiService(runtime);
    }

    @Bean
    SessionDirectoryApiService sessionDirectoryApiService(ManagementRuntime runtime) {
        return new SessionDirectoryApiService(runtime);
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
                                                      SessionFileIngestionService ingestion,
                                                      SessionChatStoreService chatStore) {
        return new SessionAttachmentService(fileStore, runtime, ingestion, chatStore);
    }

    @Bean
    SessionFileApiService sessionFileApiService(LocalManagementRuntime runtime,
                                                SessionAttachmentService sessionAttachmentService,
                                                SessionChatStoreService chatStore,
                                                ReadableFileService readableFileService) {
        return new SessionFileApiService(runtime, runtime.scopeSupplier(), sessionAttachmentService, chatStore,
                readableFileService);
    }

    @Bean
    SessionFileCleanup sessionFileCleanup(ManagementRuntime runtime, VectorStoreUploadSpool spool) {
        return new SessionFileCleanup(runtime, spool);
    }

    @Bean(initMethod = "start")
    TranscriptionApiService transcriptionApiService(TaskQueue queue, FileStore fileStore, LocalManagementRuntime runtime,
                                                    ObjectMapper objectMapper) {
        return new TranscriptionApiService(queue, fileStore, runtime, objectMapper, runtime.scopeSupplier());
    }
}
