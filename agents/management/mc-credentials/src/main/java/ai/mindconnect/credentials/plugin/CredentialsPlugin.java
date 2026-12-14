package ai.mindconnect.credentials.plugin;

import java.time.Clock;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.credentials.adapter.env.EncryptingConnectionRepository;
import ai.mindconnect.credentials.adapter.env.EncryptingOAuthProviderRepository;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.adapter.memory.InMemoryOAuthProviderRepository;
import ai.mindconnect.credentials.adapter.tool.ServiceConnections;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.oauth.OAuthFlow;
import ai.mindconnect.credentials.oauth.OAuthProviderContributions;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.port.out.UserRepository;

/**
 * The credentials of an installation: the accounts users attached and the
 * OAuth apps they connect through, kept where a store plugin says, in memory
 * where none does.
 *
 * <p>Installation-wide like the users. A connection's credentials and an app's
 * client secret are kept encrypted when the registry has an
 * {@link SecretCipher}.
 */
public final class CredentialsPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(CredentialsPlugin.class);

    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "credentials";
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.provideDefault(CredentialsRepositoryFactory.class, () -> new CredentialsRepositoryFactory() {
            @Override public ConnectionRepository connections() { return new InMemoryConnectionRepository(); }
            @Override public OAuthProviderRepository oAuthProviders() { return new InMemoryOAuthProviderRepository(); }
        });
        Supplier<CredentialsRepositoryFactory> stores = registry.supplier(CredentialsRepositoryFactory.class);
        registry.provide(OAuthProviderRepository.class, () -> {
            OAuthProviderRepository stored = stores.get().oAuthProviders();
            return registry.find(SecretCipher.class)
                    .<OAuthProviderRepository>map(key -> new EncryptingOAuthProviderRepository(stored, key))
                    .orElse(stored);
        });
        registry.provide(ConnectionRepository.class, () -> {
            ConnectionRepository stored = stores.get().connections();
            SecretCipher key = registry.find(SecretCipher.class).orElse(null);
            if (key == null) {
                log.warn("No SecretCipher — connection credentials are stored unencrypted");
                return stored;
            }
            return new EncryptingConnectionRepository(stored, key);
        });
        // The registry's tools say what to connect and how to test it; OAuth renews a signed-in one first.
        registry.provide(ConnectionService.class, () -> new DefaultConnectionService(
                registry.get(ConnectionRepository.class), Clock.systemUTC(), new ConnectionTools(
                        () -> registry.find(ToolRegistry.class),
                        connection -> registry.get(OAuthConnections.class).ensureFresh(connection),
                        () -> registry.find(NotificationService.class))));
        registry.provide(OAuthProviderContributions.class,
                () -> new OAuthProviderContributions(registry.get(OAuthProviderRepository.class)));
        registry.provide(OAuthFlow.class, () -> new OAuthFlow(registry.get(ObjectMapper.class)));
        registry.provide(OAuthConnections.class, () -> new OAuthConnections(registry.get(ConnectionService.class),
                registry.get(OAuthProviderRepository.class), registry.get(OAuthFlow.class)));
        registry.provide(ConnectionResolver.class, () -> new ServiceConnections(
                registry.get(ConnectionService.class), registry.get(OAuthConnections.class)::ensureFresh));
    }

    /** What an earlier encryption scheme wrote is rewritten, and the class path's OAuth apps are stored. */
    @Override
    public void start() {
        if (installedIn.get(OAuthProviderRepository.class) instanceof EncryptingOAuthProviderRepository encryptingOAuthProviderRepository) {
            logRewritten(encryptingOAuthProviderRepository.rewriteEarlierScheme(), "OAuth provider(s)");
        }
        if (installedIn.get(ConnectionRepository.class) instanceof EncryptingConnectionRepository encryptingConnectionRepository) {
            installedIn.find(UserRepository.class).ifPresent(userRepository -> logRewritten(encryptingConnectionRepository.rewriteEarlierScheme(
                    userRepository.findAll().stream().map(User::id).toList()), "connection(s)"));
        }
        installedIn.get(OAuthProviderContributions.class).install();
    }

    private static void logRewritten(int records, String what) {
        if (records > 0) {
            log.info("{} {} rewritten from the earlier encryption scheme to AES-GCM", records, what);
        }
    }
}
