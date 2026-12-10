package ai.mindconnect.plugin.setting;

import java.nio.file.Path;

/** The settings that plugins of every product line read alike, declared once so one value moves all of them. */
public final class SharedSetting {

    /**
     * Where the installation keeps its files, a folder per namespace below it. Relative to the
     * working directory: the default {@code data} is the directory {@code ./data}.
     */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    /** The installation's own namespace: start-up works in it, and nobody deletes it. */
    public static final Setting<String> NAMESPACE = Setting.text("namespace",
            "the installation's own namespace, which start-up works in and nobody deletes").defaultsTo("local");

    private SharedSetting() {
    }
}
