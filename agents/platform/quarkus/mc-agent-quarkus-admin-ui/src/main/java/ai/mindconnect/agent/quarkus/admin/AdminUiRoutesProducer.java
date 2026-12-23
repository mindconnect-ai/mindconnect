package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.profile.NamespaceSwitchReset;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.host.namespace.NamespaceChoice;
import ai.mindconnect.agent.quarkus.security.SignedInUser;
import ai.mindconnect.agent.quarkus.ui.endpoint.UiEndpointFilter;
import ai.mindconnect.agent.quarkus.ui.endpoint.UiEndpointFilterSelection;
import ai.mindconnect.agent.quarkus.ui.endpoint.UiRouterCustomizer;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiRequestCustomizer;
import ai.mindconnect.ui.endpoint.UiAppShell;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * What the {@link AdminUi} hands the application around its screens: its routes and shell for the
 * application's router, what a request tells its screens, and what the chat screens get from it.
 */
@Singleton
public class AdminUiRoutesProducer {

    @Produces
    @Singleton
    UiRouterCustomizer adminEndpoints(AdminUi adminUi, UiEndpointFilterSelection endpointFilterSelection) {
        return router -> adminUi.mountOn(router, endpointFilterSelection.filtersAround());
    }

    @Produces
    @Singleton
    UiAppShell spaShell(AdminUi adminUi) {
        return adminUi.appShell();
    }

    /** After a switch of namespace the session's choice is forgotten, so the address decides again. */
    @Produces
    @Singleton
    UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return new UiEndpointFilter(NamespaceSwitchReset::changesNamespace,
                NamespaceSwitchReset.forgettingSessionNamespace(NamespaceChoice.SESSION_KEY));
    }

    /** The name and address the profile screen shows as coming from the sign-in. */
    @Produces
    @Singleton
    VertxUiRequestCustomizer signInOfTheRequest() {
        return (context, request) -> SignedInUser.of(context).ifPresent(user -> {
            request.value(ProfileUiService.SIGN_IN_NAME, user.displayName());
            request.value(ProfileUiService.SIGN_IN_EMAIL, user.email());
        });
    }

    @Produces
    @Singleton
    AdminChatConnectionSource adminChatConnectionSource(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatConnectionSource();
    }

    @Produces
    @Singleton
    AdminChatHost adminChatHost(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatHost();
    }
}
