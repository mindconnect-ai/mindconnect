package ai.mindconnect.agent.starter.session.setting;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * A setting of the runtime read from the application's properties, the way the runtime reads it: the
 * property of the setting's key under {@code mindconnect}, its former keys, its parser and its
 * default. For what the Spring side decides before the runtime is built — which configuration
 * applies, which namespace start-up works in — so it decides as the runtime will.
 */
public final class PropertySetting {

    private static final String FILE_STARTER = "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration";
    private static final String POSTGRES_STARTER = "ai.mindconnect.agent.starter.postgres.PostgresPersistenceAutoConfiguration";

    /** Read once per environment: a former key is warned about once, not by every condition that asks. */
    private static final Map<Environment, Persistence> PERSISTENCE = Collections.synchronizedMap(new WeakHashMap<>());

    private PropertySetting() {
    }

    /** The application's properties as the runtime's settings: {@code key} is {@code mindconnect.<key>}. */
    public static SettingSource source(Environment environment) {
        return key -> Optional.ofNullable(environment.getProperty("mindconnect." + key));
    }

    /** What the properties say for {@code setting}, else its default. */
    public static <T> T read(Environment environment, Setting<T> setting) {
        return registry(environment).getSetting(setting);
    }

    /**
     * Where the stores keep what they keep: {@code mindconnect.persistence.kind}, formerly
     * {@code mindconnect.persistence}, by default {@code file}.
     */
    public static Persistence persistence(Environment environment) {
        return PERSISTENCE.computeIfAbsent(environment, read -> registry(read).get(SettingService.class)
                .get(PersistenceSetting.class).kind());
    }

    /**
     * Whether the users are kept by the persistence starter of the installation's kind:
     * {@code mc-agent-starter-file} under {@code file}, {@code mc-agent-starter-postgres} under {@code postgres}.
     * Under {@code memory}, or without that starter, the runtime still has users, but nobody signs in to them:
     * the security configuration stays away and the namespaces know no user behind a request. The starters are
     * named, not referenced: neither is a dependency of this one. {@link ConditionalOnUserStore} asks the same.
     */
    public static boolean hasUserStore(Environment environment, ClassLoader classLoader) {
        return switch (persistence(environment)) {
            case FILE -> ClassUtils.isPresent(FILE_STARTER, classLoader);
            case POSTGRES -> ClassUtils.isPresent(POSTGRES_STARTER, classLoader);
            case MEMORY -> false;
        };
    }

    private static PluginRegistry registry(Environment environment) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> source(environment));
        return registry;
    }
}
