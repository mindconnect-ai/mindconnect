package ai.mindconnect.user.plugin;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.common.env.EnvVarSource;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.user.adapter.env.EncryptingUserRepository;
import ai.mindconnect.user.adapter.env.UserEnvVarResolver;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.adapter.memory.InMemoryNotificationRepository;
import ai.mindconnect.user.adapter.memory.InMemoryPreferenceRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserToolRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.user.service.DefaultUserService;
import ai.mindconnect.user.service.UserTimeZones;

/**
 * The users of an installation, in the runtime they feed: the runtime asks
 * their time zones for the prompt and their own variables for a
 * configuration's {@code ${VAR}}, so the stores live where the runtime is
 * built, not in the host around it — a host bean would need the runtime's
 * mapper before the runtime exists. The stores are the
 * {@link UserRepositoryFactory} a store plugin provides, in memory where none does;
 * the services over them — tokens, notices, preferences, each user's own tools
 * and the source of them the runtime lays over an agent's list — are made here too.
 *
 * <p>Installation-wide, not per namespace: a user is the same person in every
 * namespace. A user's own variables are secrets, kept encrypted when the
 * registry has an {@link EncryptionHelper}.
 */
public final class UserPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(UserPlugin.class);

    /** The zone of a user without one of their own, such as {@code Europe/Zurich}; blank for the JVM's. */
    public static final Setting<String> TIME_ZONE = Setting.text("time-zone",
            "the zone of a user without one of their own, such as Europe/Zurich; blank for the JVM's").defaultsTo("");

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it")
            .defaultsTo(Path.of("data"));

    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "users";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(TIME_ZONE);
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.provideDefault(UserRepositoryFactory.class, InMemoryStores::new);
        // One set of stores, made when the first one is asked for.
        Supplier<UserRepositoryFactory> stores = registry.supplier(UserRepositoryFactory.class);
        registry.provide(UserRepository.class, () -> encrypting(stores.get().users(), registry));
        registry.provide(ApiTokenRepository.class, () -> stores.get().apiTokens());
        registry.provide(UserToolRepository.class, () -> stores.get().userTools());
        registry.provide(NotificationRepository.class, () -> stores.get().notifications());
        registry.provide(PreferenceRepository.class, () -> stores.get().preferences());
        registry.provide(UserService.class, () -> new DefaultUserService(registry.get(UserRepository.class)));
        UserServices.provide(registry);
        registry.provide(UserTimeZone.class, () -> {
            ZoneId zone = zone(registry);
            return zone == null
                    ? new UserTimeZones(registry.get(UserService.class))
                    : new UserTimeZones(registry.get(UserService.class), zone);
        });
        registry.contribute(EnvVarSource.class, new EnvVarSource(() -> new UserEnvVarResolver(
                registry.get(UserRepository.class), registry.get(ScopeSupplier.class))));
    }

    /** Read on start, not on the first prompt: a zone that is no zone is an error while starting. */
    @Override
    public void start() {
        zone(installedIn);
    }

    private static ZoneId zone(PluginRegistry registry) {
        String installationZone = registry.setting(TIME_ZONE);
        return installationZone.isBlank() ? null
                : UserTimeZone.parse(installationZone).orElseThrow(() -> new IllegalStateException(
                        "mindconnect.time-zone is not a time zone: \"" + installationZone
                                + "\". Use an id such as Europe/Zurich."));
    }

    private static UserRepository encrypting(UserRepository userRepository, PluginRegistry registry) {
        EncryptionHelper encryption = registry.find(EncryptionHelper.class).orElse(null);
        if (encryption == null) {
            log.warn("No EncryptionHelper — users' own variables are stored unencrypted");
            return userRepository;
        }
        EncryptingUserRepository encrypting = new EncryptingUserRepository(userRepository, encryption);
        int rewritten = encrypting.rewriteEarlierScheme();
        if (rewritten > 0) {
            log.info("{} user record(s) rewritten from the earlier encryption scheme to AES-GCM", rewritten);
        }
        return encrypting;
    }

    /** The users in memory, gone with the process: a test, a demo. */
    private static final class InMemoryStores implements UserRepositoryFactory {
        @Override public UserRepository users() { return new InMemoryUserRepository(); }
        @Override public ApiTokenRepository apiTokens() { return new InMemoryApiTokenRepository(); }
        @Override public UserToolRepository userTools() { return new InMemoryUserToolRepository(); }
        @Override public NotificationRepository notifications() { return new InMemoryNotificationRepository(); }
        @Override public PreferenceRepository preferences() { return new InMemoryPreferenceRepository(); }
    }
}
