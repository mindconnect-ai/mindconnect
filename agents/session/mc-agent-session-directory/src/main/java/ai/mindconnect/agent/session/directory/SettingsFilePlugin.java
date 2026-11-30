package ai.mindconnect.agent.session.directory;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.session.api.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.api.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * Permission rules and model settings from {@code settings.json} files — the user's, and the
 * project's a session works in, which may only narrow — and "allow always" written back to the
 * user's file, so it outlasts the process. A harness on one machine wants that; a server keeps its
 * rules in its configuration and leaves this out.
 */
public final class SettingsFilePlugin implements Plugin {

    /** The name of a settings file, in the user's directory. */
    public static final String FILE_NAME = "settings.json";

    /** Where a project keeps its settings, relative to the working directory. */
    public static final String PROJECT_SETTINGS = ".mindconnect/" + FILE_NAME;

    /** The directory of the user's settings file. Required: "allow always" needs a file even outside a project. */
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
        SettingsFiles files = new SettingsFiles(Path.of(registry.setting(USER_SETTINGS)),
                registry.supplier(SessionStore.class), registry.supplier(ObjectMapper.class));
        registry.contribute(PermissionRuleSource.class, files);
        registry.contribute(ModelSettingsResolver.class, files);
        // In place of the memory kept with the session: an approval for good is a rule in the file.
        registry.provide(ApprovalMemory.class, () -> files);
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
}
