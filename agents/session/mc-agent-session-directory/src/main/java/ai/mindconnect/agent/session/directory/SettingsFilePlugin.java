package ai.mindconnect.agent.session.directory;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Permission rules and model settings from {@code settings.json} files — the user's, and the
 * project's a session works in, which may only narrow — "allow always" written back to the
 * user's file, so it outlasts the process, and the commands the user's file wants run around tool
 * calls. A harness on one machine wants that; a server keeps its
 * rules in its configuration and leaves this out.
 */
public final class SettingsFilePlugin implements Plugin {

    /** The name of the mindconnect directory, in a person's home as in a project. */
    public static final String DIRECTORY_NAME = ".mindconnect";

    /**
     * The home of one person on their own machine, {@code ~/.mindconnect}, where a program is not
     * told another: the directory of their {@code settings.json}, {@code AGENTS.md}, skills and
     * agents, and the data of a local runtime.
     */
    public static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), DIRECTORY_NAME);

    /** The name of a settings file, in the user's directory. */
    public static final String FILE_NAME = "settings.json";

    /** Where a project keeps its settings, relative to the working directory. */
    public static final String PROJECT_SETTINGS = DIRECTORY_NAME + "/" + FILE_NAME;

    /** The directory of the user's settings file. */
    public static final Setting<String> USER_SETTINGS = Setting.text("agent.settings.user-dir",
            "the directory of the user's settings.json");

    @Override
    public String name() {
        return "settings-files";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(USER_SETTINGS);
    }

    @Override
    public void install(PluginRegistry registry) {
        SettingsFiles files = new SettingsFiles(Path.of(registry.getSetting(USER_SETTINGS)),
                registry.supplier(SessionStore.class), registry.supplier(ObjectMapper.class));
        registry.contribute(PermissionRuleSource.class, files);
        registry.contribute(ModelSettingsResolver.class, files);
        ToolCommandHook commandHook = new ToolCommandHook(
                Path.of(registry.getSetting(USER_SETTINGS)).resolve(FILE_NAME), registry.supplier(ObjectMapper.class));
        registry.before(SessionHook.TOOL_CALL, commandHook);
        registry.after(SessionHook.TOOL_CALL, commandHook);
    }

    /**
     * The model the user's {@code settings.json} in {@code userDirectory} names, for a program that
     * has to know it before it builds its runtime; empty when the file names none.
     *
     * @throws IllegalStateException if the file is malformed or a model field has the wrong type
     */
    public static Optional<String> model(Path userDirectory) {
        return Optional.ofNullable(SettingsFile.read(userDirectory.resolve(FILE_NAME),
                new JsonMapperFactory(List.of()).create()).modelSettings().model());
    }

    /**
     * The permission rules of the top-level {@code permissions} lists of {@code file}, a file shaped
     * like {@code settings.json} — for a program that adds rules of its own, such as a company's file
     * a developer cannot change, as a {@code PermissionRuleSource}. Its {@code projects} are not read.
     * None for a file that is not there.
     *
     * @throws IllegalStateException if the file is malformed or a list has the wrong type
     */
    public static List<PermissionRule> permissionRules(Path file) {
        return SettingsFile.read(file, new JsonMapperFactory(List.of()).create()).rules();
    }

    /**
     * {@link #model}, checked against the model configs a program gives its runtime: a model the
     * file names has to be one of them, which is said before the runtime is built rather than at
     * the first turn. No names, for a program whose models are not configs, check nothing.
     *
     * @throws IllegalStateException as {@link #model}, and when the file names a model none of
     *                               {@code configNames} is called
     */
    public static Optional<String> modelAmong(Path userDirectory, Collection<String> configNames) {
        Optional<String> model = model(userDirectory);
        if (model.isPresent() && !configNames.isEmpty() && !configNames.contains(model.get())) {
            throw new IllegalStateException("The settings file " + userDirectory.resolve(FILE_NAME)
                    + " names the model \"" + model.get() + "\", but the model configs are " + configNames);
        }
        return model;
    }
}
