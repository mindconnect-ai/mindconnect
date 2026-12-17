package ai.mindconnect.agent.management.directory;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Where the sessions of an installation work: each user's home, the
 * directories a session may be pointed at, a session's own directory and
 * its removal with the session — and what the model is told about them.
 */
public final class DirectoryPlugin implements Plugin {

    /** The template of a user's home, with {@code {user}}; blank: a folder per namespace under the data directory. */
    public static final Setting<String> USERS_HOME = Setting.text("users.home",
            "the template of a user's home, with {user}; blank for a folder per namespace under the data directory")
            .defaultsTo("");

    /** The one tree sessions may work in; blank: each user's home. */
    public static final Setting<String> WORKING_DIR_ROOT = Setting.text("tools.working-dir-root",
            "the one tree sessions may work in; blank for each user's home").defaultsTo("");

    /** Whether a user may point a session at another directory. */
    public static final Setting<Boolean> CHOICE = Setting.flag("working-dirs.choice",
            "whether a user may point a session at another directory").defaultsTo(true);

    /** Whether deleting a session deletes its own directory under the user's home; off: files stay. */
    public static final Setting<Boolean> DELETE_SESSION_DIRECTORY = Setting.flag("sessions.delete-directory",
            "whether deleting a session also deletes its own directory under the user's home").defaultsTo(false);

    @Override
    public String name() {
        return "directories";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY, USERS_HOME, WORKING_DIR_ROOT, CHOICE,
                DELETE_SESSION_DIRECTORY, DirectoryPromptPlugin.USER_INSTRUCTIONS);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Under the namespace the current call works in, so every namespace has its own homes.
        registry.provide(UserHome.class, () -> {
            String usersHome = registry.getSetting(USERS_HOME);
            Path dataDir = registry.getSetting(InstallationSetting.DATA_DIRECTORY);
            return !usersHome.isBlank() ? UserHome.of(usersHome)
                    : UserHome.underCurrent(() -> dataDir.resolve(registry.get(ScopeSupplier.class).namespace().value())
                            .toAbsolutePath());
        });
        registry.provide(WorkingDirPolicy.class, () -> {
            String workingDirRoot = registry.getSetting(WORKING_DIR_ROOT);
            // The home template is asked per call, not now: there is no namespace yet.
            WorkingDirPolicy policy = workingDirRoot.isBlank()
                    ? WorkingDirPolicy.withinCurrent(registry.get(UserHome.class)::template)
                    : WorkingDirPolicy.within(workingDirRoot);
            return policy.withChoice(registry.getSetting(CHOICE));
        });
        registry.provide(WorkingDirBrowser.class, () -> new WorkingDirBrowser(registry.get(WorkingDirPolicy.class)));
        registry.provide(SessionDirectoryPolicy.class, () -> new RootedSessionDirectoryPolicy(
                registry.get(WorkingDirPolicy.class), registry.get(UserHome.class)));
        // A deleted session leaves its directory unless the installation says so: deleting a chat must not take files with it.
        if (registry.getSetting(DELETE_SESSION_DIRECTORY)) {
            registry.contribute(SessionCleanup.class, session -> new SessionDirectoryCleanup(registry.get(UserHome.class)).onDeleted(session));
        }
        new DirectoryPromptPlugin().install(registry);
    }
}
