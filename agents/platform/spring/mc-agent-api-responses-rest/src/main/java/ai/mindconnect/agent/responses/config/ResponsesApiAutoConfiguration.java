package ai.mindconnect.agent.responses.config;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.protocol.runtime.AgentRuntimeBackend;
import ai.mindconnect.agent.responses.ModelResolver;
import ai.mindconnect.agent.responses.ResponsesMapper;
import ai.mindconnect.agent.responses.SessionBinder;
import ai.mindconnect.agent.responses.UrlFetcher;
import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.Optional;

/**
 * Wires the Responses API onto whatever runtime the host application already
 * has. An app includes this module; nothing else is needed, and nothing here
 * is specific to one host.
 */
@AutoConfiguration(after = ApiRestAutoConfiguration.class)
@ConditionalOnWebApplication
@ComponentScan(basePackages = "ai.mindconnect.agent.responses.controller")
public class ResponsesApiAutoConfiguration {

    /**
     * The agent that answers when {@code model} names an llm-config rather
     * than an agent — the model moves, the agent stays.
     */
    @Value("${mindconnect.responses.default-agent:" + ManagedAgent.DEFAULT_CHAT_AGENT + "}")
    private String defaultAgent;

    /**
     * The backend, acting for the authenticated caller of each request
     * (the user of the request's {@link ScopeSupplier scope}). With a file store and the chat's attach service,
     * a file part lands on the session the way a chat upload does.
     */
    @Bean
    @ConditionalOnMissingBean
    public AgentRuntimeBackend responsesRuntimeBackend(PluginRegistry registry, ManagementRuntime runtime,
                                                       ScopeSupplier scope) {
        AgentRuntimeBackend backend = AgentRuntimeBackend.on(registry, () -> RequestCaller.requireCaller(scope));
        Optional<FileStore> store = runtime.find(FileStore.class);
        Optional<SessionAttachmentService> attachmentService = runtime.find(SessionAttachmentService.class);
        if (store.isEmpty() || attachmentService.isEmpty()) {
            return backend;
        }
        return backend.withFiles(store.get(), (sessionId, stored) -> {
            SessionAttachmentService.AttachResult result = attachmentService.get()
                    .attach(sessionId, stored.id(), SessionAttachmentService.Indexing.AS_AGENT)
                    .orElseThrow(() -> new IllegalArgumentException(stored.name() + ": unknown file " + stored.id()));
            if (!result.success()) {
                throw new IllegalArgumentException(result.message());
            }
            return result.message();
        });
    }

    @Bean
    @ConditionalOnMissingBean
    public ModelResolver responsesModelResolver(ManagementRuntime runtime) {
        return new ModelResolver(runtime.agentManagement(),
                runtime.get(LlmConfigRepository.class), defaultAgent, caller -> adminOrNoNamespaces(runtime, caller));
    }

    /**
     * Who may name an llm-config: an admin of the namespace the request works in, as the Admin UI
     * asks it; everybody where there are no namespaces.
     */
    private static boolean adminOrNoNamespaces(ManagementRuntime runtime, UserId caller) {
        Optional<NamespaceService> namespaces = runtime.find(NamespaceService.class);
        Optional<ScopeSupplier> scope = runtime.find(ScopeSupplier.class);
        if (namespaces.isEmpty() || scope.isEmpty()) return true;
        return caller != null && namespaces.get().isAdmin(caller, scope.get().namespace());
    }

    @Bean
    @ConditionalOnMissingBean
    public SessionBinder responsesSessionBinder(AgentRuntimeBackend backend, ManagementRuntime runtime) {
        return new SessionBinder(backend, runtime.sessionManagement(), runtime.agentManagement());
    }

    /**
     * Hosts a request's {@code image_url} or {@code file_url} may name although they are not public,
     * comma-separated; every other host must resolve to public addresses only.
     */
    @Value("${mindconnect.responses.fetch.allowed-hosts:}")
    private String fetchAllowedHosts;

    @Bean
    @ConditionalOnMissingBean
    public ResponsesMapper responsesMapper(@Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper json) {
        return new ResponsesMapper(json, UrlFetcher.allowing(UrlFetcher.hosts(fetchAllowedHosts)));
    }
}
