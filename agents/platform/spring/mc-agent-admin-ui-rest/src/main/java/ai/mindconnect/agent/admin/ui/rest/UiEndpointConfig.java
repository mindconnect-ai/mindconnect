package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.migration.MigrationUiService;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;


/**
 * What the screens' endpoints — the {@code @UiEndpoint} services, which the adapter of
 * mc-semantic-ui-endpoint-spring mounts beside the controllers, behind the same filters and interceptors — get from
 * Spring where the controllers got it from Spring MVC: the caller, the admin shell around a screen, and the answer
 * to a refusal. An {@code AccessDeniedException} needs nothing here: {@code AccessDeniedAdvice} applies to the
 * router's handlers as it does to the controllers.
 */
@Configuration
public class UiEndpointConfig {

    /**
     * The packages of the services whose endpoints are the admin screens: this module's, and those of the
     * embedded MCP gateway and registry screens, named as strings since this module must not depend on them.
     */
    public static final List<String> SCREENS = List.of(AboutUiService.class.getPackageName(),
            AgentUiService.class.getPackageName(), SkillUiService.class.getPackageName(),
            LlmConfigUiService.class.getPackageName(), ToolCatalogUiService.class.getPackageName(),
            VectorStoreUiService.class.getPackageName(), SessionUiService.class.getPackageName(),
            AccessUiService.class.getPackageName(), ProfileUiService.class.getPackageName(),
            ExtensionUiService.class.getPackageName(), MigrationUiService.class.getPackageName(),
            "ai.mindconnect.mcp.gateway.admin.ui", "ai.mindconnect.agent.registry.admin.ui");

    /**
     * The caller, as the controllers' {@code @CurrentUser}: worked out when an endpoint asks for it, and then a
     * 401 for a request nobody is signed in for; an endpoint that never asks works signed out.
     */
    @Bean
    UiRequestCustomizer callerOfTheRequest(CurrentUsers currentUsers) {
        return (http, request) -> request.value(UserId.class, () -> CurrentUserWebConfig.requireCaller(currentUsers));
    }

    /**
     * Lays the admin shell around a screen of the admin endpoints, as {@code AdminLayoutAdvice} does for the
     * controllers' pages; the endpoints of other modules are left as they answer.
     */
    @Bean
    UiEndpointFilter adminLayout(AdminLayoutFactory layoutFactory) {
        return UiEndpointFilter.of(UiEndpointConfig::isScreen, (request, next) -> {
            UiResponse response = next.handle(request);
            return response instanceof UiResponse.Page page ? UiResponse.page(layoutFactory.wrap(page.page()))
                    : response;
        });
    }

    /** Whether the endpoints of {@code type} are admin screens, which get the admin shell. */
    public static boolean isScreen(Class<?> type) {
        return SCREENS.stream().anyMatch(screens -> type.getPackageName().equals(screens)
                || type.getPackageName().startsWith(screens + "."));
    }

    @Bean
    UiRouterCustomizer domainRefusal() {
        return UiEndpointConfig::refusals;
    }

    /**
     * What the screens refuse with a {@link DomainException}: not found as such, invalid as a call that cannot be
     * used, both without a body; what cannot be shown now as unavailable and an action that failed as failed, both
     * with the reason. Any other code is thrown on to Spring's handling.
     */
    public static UiRouter refusals(UiRouter router) {
        return router.onError(DomainException.class, e -> switch (e.code()) {
            case "NOT_FOUND" -> UiResponse.notFound();
            case "INVALID" -> UiResponse.invalid(null);
            case SessionUiService.UNAVAILABLE -> UiResponse.unavailable(e.getMessage());
            case SessionUiService.FAILED -> UiResponse.failed(e.getMessage());
            default -> throw e;
        });
    }
}
