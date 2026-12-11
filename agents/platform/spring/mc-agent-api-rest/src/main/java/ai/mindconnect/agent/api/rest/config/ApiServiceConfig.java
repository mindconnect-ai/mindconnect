package ai.mindconnect.agent.api.rest.config;

import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.api.service.FileUsageService;
import ai.mindconnect.agent.api.service.IngestionWorkflowExecution;
import ai.mindconnect.agent.api.service.LlmConfigTestService;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.api.service.SkillService;
import ai.mindconnect.agent.api.service.TranscriptionChannels;
import ai.mindconnect.agent.api.service.TranscriptionJobService;
import ai.mindconnect.agent.api.service.VectorStoreContents;
import ai.mindconnect.agent.api.service.VectorStoreManagementService;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Makes the services behind the endpoints of the REST API, the chat and the admin screens. Vector stores, the
 * workflow engine and the LLM gateways are optional in a host application: they are looked up at each use.
 */
@Configuration
public class ApiServiceConfig {

    /** Where uploads are spooled that have no other place. */
    private static final String TOOLS_BASE_DIR = "${mindconnect.tools.base-dir:#{systemProperties['user.home']}}";

    @Bean
    AgentService agentService(PluginRegistry registry) {
        return new AgentService(registry);
    }

    /** On the skills as the application's beans hold them, so that a host's own guard on writing them applies too. */
    @Bean
    SkillService skillService(SkillRepository skillRepository, ObjectProvider<UserSkillDirectory> userSkillDirectory) {
        return new SkillService(skillRepository, optional(userSkillDirectory));
    }

    @Bean
    SessionTurns sessionTurns(PluginRegistry registry) {
        return new SessionTurns(registry);
    }

    @Bean
    ChatOpening chatOpening(PluginRegistry registry) {
        return new ChatOpening(registry);
    }

    @Bean
    FileUsageService fileUsageService(ObjectProvider<VectorStoreService> stores, PluginRegistry registry) {
        return new FileUsageService(optional(stores), registry);
    }

    @Bean
    LlmConfigTestService llmConfigTestService(DefaultLlmChatGateway chatGateway,
                                              ObjectProvider<LlmEmbeddingGateway> embeddings,
                                              ObjectProvider<LlmTranscriptionGateway> transcription,
                                              ObjectProvider<LlmSpeechGateway> speech) {
        return new LlmConfigTestService(chatGateway, optional(embeddings), optional(transcription), optional(speech));
    }

    @Bean
    IngestionWorkflowExecution ingestionWorkflowExecution(ObjectProvider<WorkflowDataRepository> workflows,
                                                          ObjectProvider<EnvVarResolver> environment,
                                                          PluginRegistry registry) {
        return new IngestionWorkflowExecution(optional(workflows), optional(environment), registry);
    }

    @Bean
    VectorStoreManagementService vectorStoreManagementService(ObjectProvider<VectorStoreService> stores,
                                                  ObjectProvider<FileStore> fileStore,
                                                  @Value(TOOLS_BASE_DIR) String toolsBaseDir,
                                                  ObjectProvider<DocumentTextReader> documentReader,
                                                  IngestionWorkflowExecution ingestionWorkflow) {
        return new VectorStoreManagementService(optional(stores), optional(fileStore), toolsBaseDir, optional(documentReader),
                ingestionWorkflow);
    }

    @Bean
    VectorStoreContents vectorStoreContents(ObjectProvider<VectorStoreService> stores,
                                            ObjectProvider<FileStore> files) {
        return new VectorStoreContents(optional(stores), optional(files));
    }

    @Bean
    SessionFileService sessionFileService(FileStore fileStore, ObjectProvider<VectorStoreService> stores,
                                          ObjectProvider<ToolActivation> activations, PluginRegistry registry,
                                          ObjectProvider<WorkflowDataRepository> workflows,
                                          @Value(TOOLS_BASE_DIR) String toolsBaseDir,
                                          ObjectProvider<UserHome> userHome,
                                          ObjectProvider<EnvVarResolver> environment) {
        return new SessionFileService(fileStore, optional(stores), optional(activations), registry, optional(workflows),
                toolsBaseDir, optional(userHome), optional(environment));
    }

    @Bean
    TranscriptionChannels transcriptionChannels() {
        return new TranscriptionChannels();
    }

    /** {@link TranscriptionJobService#start} registers the queue's worker once the service is made. */
    @Bean(initMethod = "start")
    TranscriptionJobService transcriptionJobService(TaskQueue queue, FileStore fileStore,
                                                    ObjectProvider<LlmTranscriptionGateway> transcription,
                                                    TranscriptionChannels channels, ObjectMapper objectMapper) {
        return new TranscriptionJobService(queue, fileStore, optional(transcription), channels, objectMapper);
    }

    /** An optional bean, looked up at each use. */
    private static <T> Supplier<Optional<T>> optional(ObjectProvider<T> provider) {
        return () -> Optional.ofNullable(provider.getIfAvailable());
    }
}
