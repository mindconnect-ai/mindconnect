package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.namespace.NamespaceCreatorPolicy;
import ai.mindconnect.agent.admin.namespace.NamespaceMemberService;
import ai.mindconnect.agent.admin.namespace.PersonalNamespace;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceGroupUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.namespace.NoAccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.common.Facade;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.UserRepository;

import java.util.List;

/** Admin UI, namespaces part: the grants, the groups, the namespaces with their members, and the way in for a user in none. */
@Facade
public final class NamespaceAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(UserRepository.class);

    private final AccessUiService accessUiService;
    private final NamespaceGroupUiService namespaceGroupUiService;
    private final NamespaceUiService namespaceUiService;
    private final NoAccessUiService noAccessUiService;
    private final ProfileNamespaceUiService profileNamespaceUiService;

    public NamespaceAdminUi(AdminUiInput input, DefinitionAccess definitionAccess, NamespaceOffer namespaceOffer,
                            NamespaceSeeding namespaceSeeding, BrandedDocuments brandedDocuments) {
        LocalManagementRuntime runtime = input.runtime();
        NamespaceService namespaceService = runtime.namespaceService();
        UserService userService = runtime.userService();
        PersonalNamespace personalNamespace = new PersonalNamespace(namespaceService, userService,
                NamespaceCreatorPolicy.asking(runtime));
        NamespaceMemberService namespaceMemberService = new NamespaceMemberService(runtime, namespaceSeeding);

        this.accessUiService = new AccessUiService(definitionAccess);
        this.namespaceGroupUiService = new NamespaceGroupUiService(runtime, namespaceService);
        this.namespaceUiService = new NamespaceUiService(namespaceService, runtime.get(UserRepository.class),
                userService, namespaceMemberService, personalNamespace, namespaceOffer);
        this.noAccessUiService = new NoAccessUiService(brandedDocuments, personalNamespace, userService);
        this.profileNamespaceUiService = new ProfileNamespaceUiService(namespaceService, namespaceOffer,
                namespaceUiService);
    }

    public List<Object> endpoints() {
        return List.of(accessUiService, namespaceGroupUiService, namespaceUiService, noAccessUiService,
                profileNamespaceUiService);
    }

    public AccessUiService accessUiService() {
        return accessUiService;
    }

    public NamespaceGroupUiService namespaceGroupUiService() {
        return namespaceGroupUiService;
    }

    public NamespaceUiService namespaceUiService() {
        return namespaceUiService;
    }

    public NoAccessUiService noAccessUiService() {
        return noAccessUiService;
    }

    public ProfileNamespaceUiService profileNamespaceUiService() {
        return profileNamespaceUiService;
    }
}
