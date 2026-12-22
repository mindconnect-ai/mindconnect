package ai.mindconnect.agent.quarkus.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.chat.ui.session.SessionEventLiveParticipant;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.quarkus.ui.endpoint.UiEndpointFilterSelection;
import ai.mindconnect.agent.quarkus.ui.endpoint.UiRouterCustomizer;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiRequestCustomizer;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/** The chat screens as beans: the {@link ChatUi}, its routes on the application's router and the caller its screens ask for. */
@Singleton
public class ChatUiProducer {

    /** Without voice: this host serves no voice socket a browser could dictate to. */
    @Produces
    @Singleton
    ChatUi chatUi(LocalManagementRuntime runtime, PluginRegistry registry, Instance<ChatHost> chatHost,
                  Instance<ChatConnectionSource> connectionSource) {
        return new ChatUi(new ChatUiInput(runtime, ReadCheckedLlmConfigService.of(registry),
                () -> PluginTool.offeredNames(registry), registry.get(EnvVarResolver.class),
                chatHost.isResolvable() ? chatHost.get() : null,
                connectionSource.isResolvable() ? connectionSource.get() : null, null));
    }

    @Produces
    @Singleton
    MenuContribution chatMenuContribution(ChatUi chatUi) {
        return chatUi.chatSessionUiService().menuContribution();
    }

    @Produces
    @Singleton
    LiveParticipant chatLiveParticipant(LocalManagementRuntime runtime) {
        return SessionEventLiveParticipant.of(runtime);
    }

    void close(@Disposes ChatUi chatUi) {
        chatUi.close();
    }

    @Produces
    @Singleton
    UiRouterCustomizer chatEndpoints(ChatUi chatUi, UiEndpointFilterSelection endpointFilterSelection) {
        return router -> {
            router.onError(NoCallerException.class, noCaller -> UiResponse.unauthorized());
            chatUi.mountOn(router, endpointFilterSelection.filtersAround(), ChatUi.UPLOAD_TOO_LARGE);
        };
    }

    /** The caller, where a screen asks for one: the user of the scope bound around the call. */
    @Produces
    @Singleton
    VertxUiRequestCustomizer callerOfTheRequest(ScopeSupplier scope) {
        return (context, request) -> request.value(UserId.class,
                () -> scope.get().userIfAny().orElseThrow(NoCallerException::new));
    }
}
