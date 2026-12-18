package ai.mindconnect.user.plugin;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.service.DefaultUserToolCatalogue;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.adapter.tool.StoredUserToolSource;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.user.service.DefaultApiTokenService;
import ai.mindconnect.user.service.DefaultNotificationService;
import ai.mindconnect.user.service.DefaultUserToolService;
import ai.mindconnect.user.port.in.PreferenceService;
import ai.mindconnect.user.service.DefaultPreferenceService;

/**
 * The services of the {@link UserPlugin} over the users' other stores: their API tokens, their notices,
 * what their screens remember, their own tools, what they may add to them, and the source of them the runtime lays
 * over an agent's list.
 */
final class UserServices {

    private UserServices() {
    }

    static void provide(PluginRegistry registry) {
        registry.provide(ApiTokenService.class, () -> new DefaultApiTokenService(registry.get(ApiTokenRepository.class)));
        registry.provide(NotificationService.class,
                () -> new DefaultNotificationService(registry.get(NotificationRepository.class)));
        registry.provide(PreferenceService.class, () -> new DefaultPreferenceService(registry.get(PreferenceRepository.class)));
        registry.provide(UserToolService.class, () -> new DefaultUserToolService(registry.get(UserToolRepository.class)));
        // Which tools users may add: the namespace's tool settings, else the readers; a program may provide its own.
        registry.provideDefault(UserToolPolicy.class, () -> UserToolPolicy.of(() -> registry.find(ToolRepository.class)));
        registry.provide(UserToolCatalogue.class, () -> new DefaultUserToolCatalogue(
                () -> registry.find(ToolRegistry.class), registry.get(UserToolPolicy.class)));
        // What each user keeps in their own tool account, laid over an agent's list for them: read for the session's
        // user, whoever the turn runs for, so past the access checks the service handed out may carry.
        registry.provide(UserToolSource.class, () -> new StoredUserToolSource(
                new DefaultUserToolService(registry.get(UserToolRepository.class)),
                () -> registry.find(ToolRegistry.class).orElse(null), registry.get(UserToolPolicy.class)));
    }
}
