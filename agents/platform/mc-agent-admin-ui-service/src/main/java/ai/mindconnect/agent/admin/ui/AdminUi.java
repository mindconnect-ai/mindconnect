package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
import ai.mindconnect.agent.ui.shared.RequiredServiceCheck;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.UiEndpointObjectBinder;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.Facade;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.user.port.in.UserService;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Admin UI of one host: builds the shared parts once from what the host hands in and the runtime provides, then
 * the admin screens by topic (shell, agents, LLMs, vector stores, sessions, namespaces, profile, installation) and
 * those modules contribute, mounts them on the host's router in the admin layout with the app shell and the answer
 * to a refusal, and stops the task board and the live stream when closed.
 */
@Facade
public final class AdminUi implements AutoCloseable {

    public static final List<String> SCREENS = List.of(AdminUi.class.getPackageName(),
            "ai.mindconnect.mcp.gateway.admin.ui", "ai.mindconnect.mcp.export.admin.ui",
            "ai.mindconnect.agent.registry.admin.ui", "ai.mindconnect.agent.chat.ui", "ai.mindconnect.workflow.admin.ui");

    private final BrandedDocuments brandedDocuments;
    private final NamespaceOnboarding namespaceOnboarding;
    private final ShellAdminUi shellAdminUi;
    private final ProfileAdminUi profileAdminUi;
    private final AgentAdminUi agentAdminUi;
    private final LlmAdminUi llmAdminUi;
    private final VectorStoreAdminUi vectorStoreAdminUi;
    private final SessionAdminUi sessionAdminUi;
    private final InstallationAdminUi installationAdminUi;
    private final NamespaceAdminUi namespaceAdminUi;
    private final List<Object> endpoints;
    private final UiFilter adminLayout;

    public AdminUi(AdminUiInput input) {
        LocalManagementRuntime runtime = input.runtime();
        RequiredServiceCheck.requireAll("The admin UI", runtime, requiredServices());
        ScopeSupplier scope = runtime.get(ScopeSupplier.class);
        NamespaceService namespaceService = runtime.namespaceService();

        CallerSessionAccess callerSessionAccess = new CallerSessionAccess(runtime);
        SessionOwnership ownership = new SessionOwnership(runtime);
        DefinitionAccess definitionAccess = new DefinitionAccess(runtime.accessManagement(), namespaceService, scope);
        HostNamespaceResolver hostNamespaceResolver = input.host().hostNamespaceResolver();
        NamespaceOffer namespaceOffer = new NamespaceOffer(namespaceService, hostNamespaceResolver, scope,
                input.request()::addressBarHostOrNull);
        this.brandedDocuments = new BrandedDocuments(input.host().branding(), input.extensionInput().assetRegistry().orElse(null));
        this.namespaceOnboarding = new NamespaceOnboarding(namespaceService, runtime.userService(), input.host().branding(),
                hostNamespaceResolver);

        this.shellAdminUi = new ShellAdminUi(input, namespaceOffer, brandedDocuments);
        this.adminLayout = layoutAroundPages(shellAdminUi.adminLayoutFactory());
        this.profileAdminUi = new ProfileAdminUi(input, namespaceOffer, adminLayout);
        this.agentAdminUi = new AgentAdminUi(input, definitionAccess, ownership,
                profileAdminUi.adminChatConnectionSource());
        this.llmAdminUi = new LlmAdminUi(input, definitionAccess);
        this.vectorStoreAdminUi = new VectorStoreAdminUi(input);
        this.sessionAdminUi = new SessionAdminUi(input, callerSessionAccess, ownership);
        this.installationAdminUi = new InstallationAdminUi(input);
        this.namespaceAdminUi = new NamespaceAdminUi(input, definitionAccess, namespaceOffer,
                installationAdminUi.namespaceSeeding(), brandedDocuments);
        this.endpoints = endpoints(runtime, input.extensionInput().endpointContributions());
    }

    private List<Object> endpoints(LocalManagementRuntime runtime, List<AdminEndpointContribution> contributions) {
        List<Object> all = new ArrayList<>();
        for (var adminUi : List.of(shellAdminUi.endpoints(), profileAdminUi.endpoints(), agentAdminUi.endpoints(),
                llmAdminUi.endpoints(), vectorStoreAdminUi.endpoints(), sessionAdminUi.endpoints(),
                installationAdminUi.endpoints(), namespaceAdminUi.endpoints())) {
            all.addAll(adminUi);
        }
        contributions.forEach(contribution -> all.addAll(contribution.endpoints(runtime)));
        return List.copyOf(all);
    }

    public static List<Class<?>> requiredServices() {
        List<Class<?>> requiredServices = new ArrayList<>(List.of(ScopeSupplier.class, NamespaceService.class,
                UserService.class, SessionManagement.class, AgentManagement.class));
        for (List<Class<?>> partServices : List.of(ShellAdminUi.REQUIRED_SERVICES, ProfileAdminUi.REQUIRED_SERVICES,
                AgentAdminUi.REQUIRED_SERVICES, LlmAdminUi.REQUIRED_SERVICES, VectorStoreAdminUi.REQUIRED_SERVICES,
                SessionAdminUi.REQUIRED_SERVICES, InstallationAdminUi.REQUIRED_SERVICES,
                NamespaceAdminUi.REQUIRED_SERVICES)) {
            partServices.stream().filter(service -> !requiredServices.contains(service)).forEach(requiredServices::add);
        }
        return List.copyOf(requiredServices);
    }

    public List<Object> endpoints() {
        return endpoints;
    }

    public void mountOn(UiRouter router) {
        mountOn(router, type -> List.of());
    }

    public void mountOn(UiRouter router, Function<Class<?>, List<UiFilter>> hostFiltersAroundEndpointsOf) {
        router.shell(appShell());
        UiEndpointObjectBinder.bind(router, endpoints, type -> {
            List<UiFilter> filters = new ArrayList<>(isScreen(type) ? List.of(adminLayout) : List.of());
            filters.addAll(hostFiltersAroundEndpointsOf.apply(type));
            return filters;
        });
        answerRefusals(router);
    }

    public static boolean isScreen(Class<?> type) {
        return SCREENS.stream().anyMatch(screens -> type.getPackageName().equals(screens)
                || type.getPackageName().startsWith(screens + "."));
    }

    public UiFilter adminLayout() {
        return adminLayout;
    }

    public UiAppShell appShell() {
        return (request, page) -> UiResponse.html(brandedDocuments.index(request.host()));
    }

    public static UiRouter answerRefusals(UiRouter router) {
        router.onError(AccessDeniedException.class, denied -> UiResponse.forbidden(denied.getMessage()));
        return router.onError(DomainException.class, refused -> switch (refused.code()) {
            case "NOT_FOUND" -> UiResponse.notFound();
            case "INVALID" -> UiResponse.invalid(null);
            case SessionUiService.UNAVAILABLE -> UiResponse.unavailable(refused.getMessage());
            case SessionUiService.FAILED -> UiResponse.failed(refused.getMessage());
            default -> throw refused;
        });
    }

    private static UiFilter layoutAroundPages(AdminLayoutFactory layoutFactory) {
        return (request, next) -> {
            UiResponse response = next.handle(request);
            return response instanceof UiResponse.Page page ? UiResponse.page(layoutFactory.wrap(page.page(), request.session())) : response;
        };
    }

    public BrandedDocuments brandedDocuments() {
        return brandedDocuments;
    }

    public NamespaceOnboarding namespaceOnboarding() {
        return namespaceOnboarding;
    }

    public ShellAdminUi shellAdminUi() {
        return shellAdminUi;
    }

    public ProfileAdminUi profileAdminUi() {
        return profileAdminUi;
    }

    public AgentAdminUi agentAdminUi() {
        return agentAdminUi;
    }

    public LlmAdminUi llmAdminUi() {
        return llmAdminUi;
    }

    public VectorStoreAdminUi vectorStoreAdminUi() {
        return vectorStoreAdminUi;
    }

    public SessionAdminUi sessionAdminUi() {
        return sessionAdminUi;
    }

    public InstallationAdminUi installationAdminUi() {
        return installationAdminUi;
    }

    public NamespaceAdminUi namespaceAdminUi() {
        return namespaceAdminUi;
    }

    @Override
    public void close() {
        shellAdminUi.close();
    }
}
