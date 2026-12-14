package ai.mindconnect.agent.responses.config;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.protocol.runtime.AgentRuntimeBackend;
import ai.mindconnect.agent.responses.ModelResolver;
import ai.mindconnect.agent.responses.ResponsesMapper;
import ai.mindconnect.agent.responses.SessionBinder;
import ai.mindconnect.agent.responses.UrlFetcher;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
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
public class ResponsesApiConfiguration {

    /**
     * The agent that answers when {@code model} names an llm-config rather
     * than an agent — the model moves, the agent stays.
     */
    @Value("${mindconnect.responses.default-agent:" + ManagedAgent.DEFAULT_CHAT_AGENT + "}")
    private String defaultAgent;

    /**
     * The backend, acting for the authenticated caller of each request
     * ({@link CurrentCaller}). With a file store and the chat's attach service,
     * a file part lands on the session the way a chat upload does.
     */
    @Bean
    @ConditionalOnMissingBean
    public AgentRuntimeBackend responsesRuntimeBackend(PluginRegistry registry, ManagementRuntime runtime,
                                                       CurrentCaller currentCaller,
                                                       org.springframework.beans.factory.ObjectProvider<SessionAttachmentService> sessionFiles) {
        AgentRuntimeBackend backend = AgentRuntimeBackend.on(registry, () -> CurrentUserWebConfig.requireCaller(currentCaller));
        var store = registry.find(ai.mindconnect.filestore.port.out.FileStore.class);
        var attach = sessionFiles.getIfAvailable();
        if (store.isEmpty() || attach == null) {
            return backend;
        }
        return backend.withFiles(store.get(), (sessionId, stored) -> {
            var result = runtime.current().openExistingSession(sessionId)
                    .map(session -> attach.attach(session, stored))
                    .orElseThrow(() -> new IllegalArgumentException(stored.name() + ": unknown session " + sessionId));
            if (!result.success()) {
                throw new IllegalArgumentException(result.message());
            }
            return result.message();
        });
    }

    @Bean
    @ConditionalOnMissingBean
    public ModelResolver responsesModelResolver(PluginRegistry registry) {
        return new ModelResolver(registry.get(AgentManagement.class),
                registry.get(LlmConfigRepository.class), defaultAgent, caller -> adminOrNoNamespaces(registry, caller));
    }

    /**
     * Who may name an llm-config: an admin of the namespace the request works in, as the Admin UI
     * asks it; everybody where there are no namespaces.
     */
    private static boolean adminOrNoNamespaces(PluginRegistry registry, UserId caller) {
        Optional<NamespaceService> namespaces = registry.find(NamespaceService.class);
        Optional<ScopeSupplier> scope = registry.find(ScopeSupplier.class);
        if (namespaces.isEmpty() || scope.isEmpty()) return true;
        return caller != null && namespaces.get().isAdmin(caller, scope.get().namespace());
    }

    @Bean
    @ConditionalOnMissingBean
    public SessionBinder responsesSessionBinder(AgentRuntimeBackend backend, PluginRegistry registry) {
        return new SessionBinder(backend, registry.get(SessionManagement.class),
                registry.get(AgentManagement.class));
    }

    /**
     * Hosts a request's {@code image_url} or {@code file_url} may name although they are not public,
     * comma-separated; every other host must resolve to public addresses only.
     */
    @Value("${mindconnect.responses.fetch.allowed-hosts:}")
    private String fetchAllowedHosts;

    @Bean
    @ConditionalOnMissingBean
    public ResponsesMapper responsesMapper(ObjectMapper json) {
        return new ResponsesMapper(json, UrlFetcher.allowing(UrlFetcher.hosts(fetchAllowedHosts)));
    }
}
