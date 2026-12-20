package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.profile.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.profile.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.profile.UserToolUiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.common.Facade;
import ai.mindconnect.user.port.in.ApiTokenService;

import ai.mindconnect.ui.endpoint.UiFilter;
import java.util.List;
import java.time.Clock;

/**
 * Admin UI, profile part: the signed-in user's profile with tokens, connections, own tools and memory, and
 * what the admin adds to the embedded chat.
 */
@Facade
public final class ProfileAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(ApiTokenService.class, UserTimeZone.class);

    private final AdminChatConnectionSource adminChatConnectionSource;
    private final AdminChatHost adminChatHost;
    private final ApiTokenUiService apiTokenUiService;
    private final ConnectionUiService connectionUiService;
    private final UserToolUiService userToolUiService;
    private final UserMemoryUiService userMemoryUiService;
    private final ProfileUiService profileUiService;

    public ProfileAdminUi(AdminUiInput input, NamespaceOffer namespaceOffer, UiFilter adminLayout) {
        ManagementRuntime runtime = input.runtime();

        this.adminChatConnectionSource = new AdminChatConnectionSource(runtime);
        this.adminChatHost = new AdminChatHost(adminLayout);

        this.apiTokenUiService = new ApiTokenUiService(runtime.get(ApiTokenService.class), Clock.systemUTC(),
                input.request()::baseUrl, input.host().signInRequired());
        this.connectionUiService = new ConnectionUiService(runtime);
        this.userToolUiService = new UserToolUiService(runtime);
        this.userMemoryUiService = new UserMemoryUiService(runtime);
        this.profileUiService = new ProfileUiService(runtime.userService(), namespaceOffer, apiTokenUiService,
                connectionUiService, userToolUiService, userMemoryUiService, runtime.get(UserTimeZone.class));
    }

    public List<Object> endpoints() {
        return List.of(apiTokenUiService, connectionUiService, userToolUiService, userMemoryUiService,
                profileUiService);
    }

    public AdminChatConnectionSource adminChatConnectionSource() {
        return adminChatConnectionSource;
    }

    public AdminChatHost adminChatHost() {
        return adminChatHost;
    }

    public ApiTokenUiService apiTokenUiService() {
        return apiTokenUiService;
    }

    public ConnectionUiService connectionUiService() {
        return connectionUiService;
    }

    public UserToolUiService userToolUiService() {
        return userToolUiService;
    }

    public UserMemoryUiService userMemoryUiService() {
        return userMemoryUiService;
    }

    public ProfileUiService profileUiService() {
        return profileUiService;
    }
}
