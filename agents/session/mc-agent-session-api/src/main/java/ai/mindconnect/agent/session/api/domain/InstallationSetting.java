package ai.mindconnect.agent.session.api.domain;

import java.nio.file.Path;

import ai.mindconnect.plugin.Setting;

/**
 * The settings every plugin of an installation that keeps files reads alike, so one value moves all
 * of them: the sessions, the uploads and the traces on files go under the same directory.
 */
public final class InstallationSetting {

    /** Where an installation keeps its files, a folder per namespace below it. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    private InstallationSetting() {
    }
}
