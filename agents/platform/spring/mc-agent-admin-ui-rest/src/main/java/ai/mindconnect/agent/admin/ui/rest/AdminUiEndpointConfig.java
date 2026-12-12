package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateUiService;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.csrf.CsrfToken;

import java.util.List;

/**
 * Admin UI: the Spring side of the @UiEndpoint services, the caller, the form token, the admin shell
 * around a screen and the answer to a refusal.
 */
@Configuration
public class AdminUiEndpointConfig {

    public static final List<String> SCREENS = List.of(AboutUiService.class.getPackageName(),
            AgentUiService.class.getPackageName(), SkillUiService.class.getPackageName(),
            LlmConfigUiService.class.getPackageName(), ToolCatalogUiService.class.getPackageName(),
            VectorStoreUiService.class.getPackageName(), SessionUiService.class.getPackageName(),
            AccessUiService.class.getPackageName(), ProfileUiService.class.getPackageName(),
            ExtensionUiService.class.getPackageName(), InitialDataUpdateUiService.class.getPackageName(),
            "ai.mindconnect.mcp.gateway.admin.ui", "ai.mindconnect.agent.registry.admin.ui", "ai.mindconnect.agent.chat.ui");

    @Bean
    UiRequestCustomizer callerOfTheRequest(CurrentCaller currentCaller) {
        return (http, request) -> request.value(UserId.class, () -> CurrentUserWebConfig.requireCaller(currentCaller));
    }

    @Bean
    UiRequestCustomizer formTokenOfTheRequest() {
        return (http, request) -> request.value(CsrfFormToken.class, () -> http.getAttribute(CsrfToken.class.getName())
                instanceof CsrfToken token ? new CsrfFormToken(token.getParameterName(), token.getToken()) : null);
    }

    @Bean
    UiEndpointFilter adminLayout(AdminLayoutFactory layoutFactory) {
        return UiEndpointFilter.of(AdminUiEndpointConfig::isScreen, (request, next) -> {
            UiResponse response = next.handle(request);
            return response instanceof UiResponse.Page page ? UiResponse.page(layoutFactory.wrap(page.page()))
                    : response;
        });
    }

    public static boolean isScreen(Class<?> type) {
        return SCREENS.stream().anyMatch(screens -> type.getPackageName().equals(screens)
                || type.getPackageName().startsWith(screens + "."));
    }

    @Bean
    UiRouterCustomizer domainRefusal() {
        return AdminUiEndpointConfig::refusals;
    }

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
