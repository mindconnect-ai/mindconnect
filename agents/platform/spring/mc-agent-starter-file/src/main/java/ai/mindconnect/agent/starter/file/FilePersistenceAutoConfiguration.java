package ai.mindconnect.agent.starter.file;

import ai.mindconnect.credentials.oauth.OAuthProviderContributions;
import ai.mindconnect.credentials.oauth.OAuthFlow;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.user.service.PreferenceService;
import ai.mindconnect.credentials.adapter.file.FileCredentialsPlugin;
import ai.mindconnect.credentials.jackson.CredentialsJsonPlugin;
import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Import;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * File persistence for the agent runtime, the default
 * ({@code mindconnect.persistence=file}, or nothing at all): everything under
 * {@code mindconnect.data.base-dir} (default {@code data}), one directory
 * per namespace. The runtime's stores are built by the session starter from
 * {@code mindconnect.persistence}; this starter adds what is
 * installation-wide — the users and their API tokens, as a plugin of the
 * runtime, and the credentials users attached.
 *
 * <p>It declares no scope: an application works in one namespace unless it also
 * has {@code mc-agent-starter-namespace}, which binds a scope per request and
 * owns the {@code ThreadBoundScopeSupplier} bean. A host without it — the CLI, an
 * embedded server — gets a runtime fixed to {@code mindconnect.namespace},
 * which is what a single-namespace application wants and what its own start-up
 * threads can work with.
 */
@AutoConfiguration
@ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "file", matchIfMissing = true)
@Import(FilePersistenceAutoConfiguration.Exports.class)
public class FilePersistenceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(FilePersistenceAutoConfiguration.class);

    /**
     * The users, their API tokens, tools, notices and preferences, installed into the
     * runtime: the runtime asks a user's zone and own variables, so it holds the stores.
     * Installation-wide, not per namespace: a user is the same person in every namespace.
     */
    @Bean
    @ConditionalOnMissingBean(UserPlugin.class)
    UserPlugin userPlugin() {
        return new UserPlugin();
    }

    /** The users on files, under {@code mindconnect.data.base-dir}. */
    @Bean
    FileUserPlugin fileUserPlugin() {
        return new FileUserPlugin();
    }

    /**
     * The accounts users attached and the OAuth apps they connect through, installed into the runtime.
     * Installation-wide like the users, and encrypted like their variables.
     */
    @Bean
    @ConditionalOnMissingBean(CredentialsPlugin.class)
    CredentialsPlugin credentialsPlugin() {
        return new CredentialsPlugin();
    }

    /** The credentials on files, under {@code mindconnect.data.base-dir}. */
    @Bean
    FileCredentialsPlugin fileCredentialsPlugin() {
        return new FileCredentialsPlugin();
    }

    /** How stored credentials stand in JSON, for every mapper of the runtime: the stores read connections with it. */
    @Bean
    @ConditionalOnMissingBean(CredentialsJsonPlugin.class)
    CredentialsJsonPlugin credentialsJsonPlugin() {
        return new CredentialsJsonPlugin();
    }

    /** The runtime's users, for the application's own beans. */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("userRepository", UserRepository.class),
                    RegistryExport.of("apiTokenRepository", ApiTokenRepository.class),
                    RegistryExport.of("userToolRepository", UserToolRepository.class),
                    RegistryExport.of("notificationRepository", NotificationRepository.class),
                    RegistryExport.of("preferenceRepository", PreferenceRepository.class),
                    RegistryExport.of("userService", UserService.class),
                    // The zone each user lives in, for the profile page as for the runtime's prompt and tools.
                    RegistryExport.of("timeZones", UserTimeZone.class),
                    RegistryExport.of("connectionRepository", ConnectionRepository.class),
                    RegistryExport.of("oAuthProviderRepository", OAuthProviderRepository.class),
                    // What each user's screens remember; a service without a port.
                    RegistryExport.of("preferenceService", PreferenceService.class).unlessPresent(),
                    // The OAuth flow the screens drive, and the app registrations the class path brought.
                    RegistryExport.of("oAuthProviderContributions", OAuthProviderContributions.class).unlessPresent(),
                    RegistryExport.of("oAuthFlow", OAuthFlow.class).unlessPresent(),
                    RegistryExport.of("oAuthConnections", OAuthConnections.class).unlessPresent());
        }
    }
}
