package ai.mindconnect.agent.management.retention;

import java.time.Duration;
import java.util.List;

import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * How long a session tree nobody uses is kept, and the sweep that deletes it after that. Sessions
 * kept on files or in Postgres are the users' data, which an installation may have to keep or to
 * delete by rules of its own: they are never deleted unless the retention is set. Sessions in memory
 * end with the process anyway; there a day without activity is enough, so that a process that runs
 * for long does not fill up with them.
 */
public final class SessionRetentionPlugin implements Plugin {

    /** How long a session tree without activity is kept; zero or negative keeps every tree. */
    public static final Setting<Duration> RETENTION = Setting.duration("sessions.retention",
            "how long a session tree without activity is kept before it is deleted, e.g. 90d; 0 keeps it; unset, "
                    + "24h for sessions in memory and kept for good on files and in Postgres")
            .defaultsTo(Duration.ZERO);

    /** The retention where nothing is set and the sessions are kept in memory. */
    public static final Duration IN_MEMORY_RETENTION = Duration.ofHours(24);

    private final Duration whenUnset;

    /**
     * @param whenUnset the retention where {@link #RETENTION} is not set: {@link #IN_MEMORY_RETENTION} for an
     *                  installation that keeps its sessions in memory, zero for one that keeps them durably
     */
    public SessionRetentionPlugin(Duration whenUnset) {
        this.whenUnset = whenUnset;
    }

    @Override
    public String name() {
        return "session-retention";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(RETENTION);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SessionRetentionSweep.class, () -> new SessionRetentionSweep(
                registry.get(SessionRepository.class), registry.get(SessionStore.class),
                registry.get(TurnService.class), registry.get(SessionManagement.class), retention(registry),
                registry.get(ScopeSupplier.class)));
    }

    /**
     * The retention as set; unset, what the installation said when it installed this plugin — which it
     * knows from where it keeps its sessions, without opening that store.
     */
    public static Duration retention(PluginRegistry registry) {
        return registry.getSetting(RETENTION.defaultsTo(registry.plugin(SessionRetentionPlugin.class).whenUnset));
    }
}
