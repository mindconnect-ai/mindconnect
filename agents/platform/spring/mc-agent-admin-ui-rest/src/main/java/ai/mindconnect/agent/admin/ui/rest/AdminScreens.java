package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.VectorStoreUiService;
import ai.mindconnect.agent.chat.UiEndpointRegistrar;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

/**
 * Admin UI screens on the router: the @UiEndpoint services of the {@link AdminUi} with the answer to a refusal, and
 * the admin shell around every screen, its own and those of the chat, MCP gateway and registry modules.
 */
public final class AdminScreens {

    public static final List<String> SCREENS = List.of(AboutUiService.class.getPackageName(),
            AgentUiService.class.getPackageName(), SkillUiService.class.getPackageName(),
            LlmConfigUiService.class.getPackageName(), ToolCatalogUiService.class.getPackageName(),
            VectorStoreUiService.class.getPackageName(), SessionUiService.class.getPackageName(),
            AccessUiService.class.getPackageName(), ProfileUiService.class.getPackageName(),
            ExtensionUiService.class.getPackageName(), InitialDataUpdateUiService.class.getPackageName(),
            "ai.mindconnect.mcp.gateway.admin.ui", "ai.mindconnect.agent.registry.admin.ui", "ai.mindconnect.agent.chat.ui");

    private AdminScreens() {
    }

    static UiEndpointFilter adminLayout(AdminUi adminUi) {
        AdminLayoutFactory layoutFactory = adminUi.shellAdminUi().adminLayoutFactory();
        return UiEndpointFilter.of(AdminScreens::isScreen, (request, next) -> {
            UiResponse response = next.handle(request);
            return response instanceof UiResponse.Page page ? UiResponse.page(layoutFactory.wrap(page.page()))
                    : response;
        });
    }

    public static boolean isScreen(Class<?> type) {
        return SCREENS.stream().anyMatch(screens -> type.getPackageName().equals(screens)
                || type.getPackageName().startsWith(screens + "."));
    }

    static UiRouterCustomizer endpointsWithRefusals(AdminUi adminUi, ObjectProvider<UiEndpointFilter> endpointFilters) {
        UiEndpointRegistrar adminEndpointRegistrar = new UiEndpointRegistrar(adminUi.endpoints(), endpointFilters);
        return router -> {
            adminEndpointRegistrar.customize(router);
            refusals(router);
        };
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
