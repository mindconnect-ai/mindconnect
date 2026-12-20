package ai.mindconnect.credentials.plugin;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;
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
import ai.mindconnect.plugin.RegistryHook;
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
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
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
        // The registry's tools say what to connect and how to test it; OAuth renews a signed-in one first. One
        // service, so one lock per user: handed out as ConnectionService, which the access plugin checks where it
        // is installed, and as it is to OAuth and the tools, which act for the connection's user.
        Supplier<ConnectionService> unchecked = once(() -> new DefaultConnectionService(
                registry.get(ConnectionRepository.class), Clock.systemUTC(), new ConnectionTools(
                        () -> registry.find(ToolRegistry.class),
                        connection -> registry.get(OAuthConnections.class).ensureFresh(connection),
                        () -> registry.find(NotificationService.class))));
        registry.provide(ConnectionService.class, unchecked);
        registry.provide(OAuthProviderContributions.class,
                () -> new OAuthProviderContributions(registry.get(OAuthProviderRepository.class)));
        registry.provide(OAuthFlow.class, () -> new OAuthFlow(registry.get(ObjectMapper.class)));
        registry.provide(OAuthConnections.class, () -> new OAuthConnections(unchecked.get(),
                registry.get(OAuthProviderRepository.class), registry.get(OAuthFlow.class)));
        registry.provide(ConnectionResolver.class, () -> new ServiceConnections(
                unchecked.get(), registry.get(OAuthConnections.class)::ensureFresh));
    }

    /** {@code make}'s service, made the first time it is asked for and the same one after. */
    private static <T> Supplier<T> once(Supplier<T> make) {
        AtomicReference<T> made = new AtomicReference<>();
        return () -> {
            T service = made.get();
            if (service != null) return service;
            synchronized (made) {
                if (made.get() == null) made.set(make.get());
                return made.get();
            }
        };
    }

    /** What an earlier encryption scheme wrote is rewritten, and the class path's OAuth apps are stored. */
    private void prepare() {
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
