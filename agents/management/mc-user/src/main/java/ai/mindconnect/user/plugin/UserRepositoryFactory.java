package ai.mindconnect.user.plugin;

import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.out.UserToolRepository;

/**
 * The stores of the users in one place — on files, in a database, in memory — which a store plugin
 * provides and the {@link UserPlugin} serves. Each is asked once, when the runtime first needs it.
 */
public interface UserRepositoryFactory {

    UserRepository users();

    ApiTokenRepository apiTokens();

    UserToolRepository userTools();

    NotificationRepository notifications();

    PreferenceRepository preferences();
}
