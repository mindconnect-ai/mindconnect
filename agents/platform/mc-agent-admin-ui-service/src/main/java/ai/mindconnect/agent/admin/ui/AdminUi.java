package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.namespace.BrandHostNamespaceResolver;
import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.api.service.access.AccessEditingService;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * Admin UI of one host: builds the shared parts once from what the host hands in and the runtime provides, then
 * the admin screens by topic (shell, agents, LLMs, vector stores, sessions, namespaces, profile, installation),
 * and stops the task board and the live stream when closed.
 */
@Facade
public final class AdminUi implements AutoCloseable {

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

    public AdminUi(AdminUiInput input) {
        LocalManagementRuntime runtime = input.runtime();
        ScopeSupplier scope = runtime.get(ScopeSupplier.class);
        NamespaceService namespaceService = runtime.namespaceService();

        CallerAccess callerAccess = new CallerAccess(runtime);
        CallerSessionAccess callerSessionAccess = new CallerSessionAccess(new SessionAccess(runtime, callerAccess),
                input.currentCaller());
        SessionOwnership ownership = new SessionOwnership(runtime);
        DefinitionAccess definitionAccess = new DefinitionAccess(new AccessEditingService(runtime), namespaceService,
                scope);
        HostNamespaceResolver hostNamespaceResolver = new BrandHostNamespaceResolver(input.host().branding());
        NamespaceOffer namespaceOffer = new NamespaceOffer(namespaceService, hostNamespaceResolver, scope,
                input.request()::addressBarHostOrNull);
        this.brandedDocuments = new BrandedDocuments(input.host().branding(), input.extensionInput().assetRegistry().orElse(null));
        this.namespaceOnboarding = new NamespaceOnboarding(namespaceService, runtime.userService(), input.host().branding(),
                hostNamespaceResolver);

        this.shellAdminUi = new ShellAdminUi(input, callerAccess, namespaceOffer, brandedDocuments);
        this.profileAdminUi = new ProfileAdminUi(input, namespaceOffer);
        this.agentAdminUi = new AgentAdminUi(input, definitionAccess, callerAccess, ownership,
                profileAdminUi.adminChatConnectionSource());
        this.llmAdminUi = new LlmAdminUi(input, definitionAccess);
        this.vectorStoreAdminUi = new VectorStoreAdminUi(input);
        this.sessionAdminUi = new SessionAdminUi(input, callerSessionAccess, ownership);
        this.installationAdminUi = new InstallationAdminUi(input);
        this.namespaceAdminUi = new NamespaceAdminUi(input, definitionAccess, namespaceOffer,
                installationAdminUi.namespaceSeeding(), brandedDocuments);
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
