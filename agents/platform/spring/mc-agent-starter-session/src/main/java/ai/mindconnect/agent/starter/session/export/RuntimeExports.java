package ai.mindconnect.agent.starter.session.export;

import java.util.List;

import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.service.PreferenceService;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The runtime's services the application's own beans inject, in one place: each bean is the
 * registry's service, asked when first wanted. What nobody injects is not here: the application gets
 * it from the runtime, {@code runtime.get(X.class)}.
 *
 * <p>The session starter imports {@link Services} and {@link Stores}. {@link Users} is imported by the
 * persistence starter that installs the users ({@code mc-agent-starter-file} or {@code -postgres}), so
 * they are there before the security configuration asks whether there are users. Beside these a
 * starter exports only what the session starter cannot name: {@code mc-agent-starter-postgres} the
 * database ({@code Sql}), {@code mc-agent-security} the API tokens, notices, connections and OAuth
 * connections, {@code mc-agent-starter-extension} the extensions, {@code mc-agent-starter-registry} the
 * agent registry.
 */
public final class RuntimeExports {

    private RuntimeExports() {
    }

    /** The mapper, the sessions and turns, the agents, skills and tools, the namespaces. */
    public static final class Services extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    // Built from the modules the plugins contribute, as the application's customizers say.
                    RegistryExport.of("objectMapper", ObjectMapper.class),
                    RegistryExport.of("jsonMapperFactory", JsonMapperFactory.class),
                    // The users' own values, the namespace's, the process environment.
                    RegistryExport.of("envVarResolver", EnvVarResolver.class).unlessPresent(),
                    RegistryExport.of("runtimeSessionService", SessionService.class),
                    RegistryExport.of("runtimeTurnService", TurnService.class),
                    RegistryExport.of("agentManagement", AgentManagement.class),
                    RegistryExport.of("sessionManagement", SessionManagement.class),
                    RegistryExport.of("skillRepository", SkillRepository.class),
                    RegistryExport.of("toolRegistry", ToolRegistry.class),
                    // The namespaces, where mc-agent-starter-namespace installs them.
                    RegistryExport.of("namespaceService", NamespaceService.class).whenDefined(NamespacePlugin.class));
        }
    }

    /** The models, the traces, the queue, the files and the workflows. */
    public static final class Stores extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("llmCallTraceRepository", LlmCallTraceRepository.class),
                    RegistryExport.of("llmConfigRepository", LlmConfigRepository.class),
                    RegistryExport.of("llmPriceRepository", LlmPriceRepository.class),
                    // Reads answer only what the caller may read; writes are checked where the access plugin
                    // decorates the registry's store, the service made on it.
                    RegistryExport.of("llmConfigService", LlmConfigService.class, ReadCheckedLlmConfigService::of),
                    RegistryExport.of("llmTranscription", LlmTranscriptionGateway.class),
                    RegistryExport.of("llmSpeech", LlmSpeechGateway.class),
                    // The local queue by its class, closed with the context: the plugin that makes the queue in
                    // memory or in the database does not close it.
                    RegistryExport.of("taskQueue", LocalTaskQueue.class,
                            registry -> (LocalTaskQueue) registry.get(TaskQueue.class)).closedBy("close"),
                    RegistryExport.of("fileStore", FileStore.class),
                    RegistryExport.of("vectorStoreService", VectorStoreService.class),
                    // Reads answer only what the caller may read; writes are checked on the registry's store.
                    RegistryExport.of("workflowDataRepository", WorkflowDataRepository.class,
                            ReadCheckedWorkflowRepository::of),
                    RegistryExport.of("workflowInstanceRepository", WorkflowInstanceRepository.class));
        }
    }

    /** The runtime's users. */
    public static final class Users extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("userRepository", UserRepository.class),
                    RegistryExport.of("apiTokenRepository", ApiTokenRepository.class),
                    RegistryExport.of("userService", UserService.class),
                    RegistryExport.of("timeZones", UserTimeZone.class),
                    // What each user's screens remember; a service without a port.
                    RegistryExport.of("preferenceService", PreferenceService.class).unlessPresent());
        }
    }
}
