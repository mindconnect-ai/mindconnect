package ai.mindconnect.agent.admin.shell;

import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.rest.AdminUiConfig;
import ai.mindconnect.agent.admin.ui.shell.EntryUiService;
import ai.mindconnect.agent.chat.UiEndpointFilterSelection;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.security.ApiAuthentication;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.agent.ui.shared.UiEndpointObjectBinder;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.shell.starter.ShellApiAuthentication;
import ai.mindconnect.shell.starter.ShellSecurityCustomizer;
import ai.mindconnect.agent.admin.ui.agent.AgentListPage;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.user.port.in.ApiTokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * The admin UI in the app shell, where {@code shell.enabled} is set: its screens and the chat's are mounted inside
 * the shell's frame in place of the admin layout, the shell's people and API tokens are mindconnect's, and what
 * mindconnect needs of security is added to the shell's chains. Sign-in, the document and the frame are the
 * shell's; nothing here knows how they are made.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = AdminUiConfig.FRAMED_BY_A_SHELL, havingValue = "true")
public class AdminShellConfig {

    private static final String ADMIN = "/admin";

    /** The admin UI by a provider, because it is built after the shell that this module is part of. */
    @Bean
    ShellModule adminShellModule(ObjectProvider<AdminUi> adminUi) {
        return new AdminShellModule(() -> adminUi.getObject().shellAdminUi().adminLayoutFactory());
    }

    @Bean
    ShellUserService shellUserService(LocalManagementRuntime runtime) {
        return new AdminShellUserService(runtime.userService());
    }

    @Bean
    ShellApiTokenService shellApiTokenService(LocalManagementRuntime runtime) {
        return new AdminShellApiTokenService(runtime.get(ApiTokenService.class), runtime.userService());
    }

    @Bean
    ShellSecurityCustomizer adminShellSecurity(UserRecorder recorder, AdminUi adminUi) {
        return new AdminShellSecurity(recorder, adminUi.namespaceOnboarding());
    }

    /** Personal API tokens and access tokens of the provider, as mindconnect's REST API takes them anywhere. */
    @Bean
    ShellApiAuthentication adminApiAuthentication(ApiAuthentication authentication) {
        return authentication::apply;
    }

    /**
     * The admin's screens inside the shell's frame. The entry screen stays out: where a browser lands first is the
     * shell's to say, and so is the sign-in page. Its address that leads to the agents is kept.
     */
    @Bean
    UiRouterCustomizer adminScreensInTheShell(AdminUi adminUi, Shell shell,
                                             ObjectProvider<UiEndpointFilter> endpointFilters) {
        return router -> {
            List<Object> screens = adminUi.endpoints().stream()
                    .filter(endpoint -> !(endpoint instanceof EntryUiService)).toList();
            UiEndpointObjectBinder.bind(router, screens, type -> {
                List<UiFilter> filters = new ArrayList<>(AdminUi.isScreen(type) ? List.of(shell.frame()) : List.of());
                filters.addAll(UiEndpointFilterSelection.filtersAround(endpointFilters).apply(type));
                return filters;
            });
            router.handle(UiRoute.get(ADMIN), request -> UiResponse.navigate(AgentListPage.NAVIGATE));
            AdminUi.answerRefusals(router);
        };
    }

    /** The chat's screens inside the shell's frame; what a chat links to in the admin stays the admin's. */
    @Bean
    AdminChatHost chatInTheShell(Shell shell) {
        return new AdminChatHost(shell.frame());
    }
}
