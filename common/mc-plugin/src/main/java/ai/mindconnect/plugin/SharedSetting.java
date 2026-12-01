package ai.mindconnect.plugin;

import java.nio.file.Path;

/** The settings that plugins of every product line read alike, declared once so one value moves all of them. */
public final class SharedSetting {

    /**
     * Where the installation keeps its files, a folder per namespace below it. Relative to the
     * working directory: the default {@code data} is the directory {@code ./data}.
     */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    private SharedSetting() {
    }
}
