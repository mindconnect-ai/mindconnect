package ai.mindconnect.agent.admin.ui.shell;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * What this server build is, for the version label in the sidebar and the
 * About dialog. Everything comes out of the jar (build-info, git.properties,
 * CHANGELOG.md); an IDE run has none of them, so there is no label.
 */
public class BuildInfo {

    private static final DateTimeFormatter MINUTE_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private final String version;
    private final Instant time;
    private final String commit;
    private final String branch;
    private final String changelog;

    /**
     * @param version the build's version; null when nothing was packaged, as in a run from the IDE
     * @param commit  the short commit id; null without git.properties
     */
    public BuildInfo(String version, Instant time, String commit, String branch) {
        this.version = version;
        this.time = time;
        this.commit = commit;
        this.branch = branch;
        this.changelog = readChangelog();
    }

    /** False for a run straight from the IDE, where nothing was packaged. */
    public boolean isKnown() {
        return version != null;
    }

    public String version() {
        return version;
    }

    /**
     * Short, to fit the sidebar: {@code v0.3.1} for a release,
     * {@code 0.3.1-SNAPSHOT · dd8d540} for a snapshot; the branch only in the dialog.
     */
    public String label() {
        String version = version();
        if (version == null) return null;
        if (!version.endsWith("-SNAPSHOT")) return "v" + version;
        String base = version.substring(0, version.indexOf('-')) + "-SNAPSHOT";
        String commit = commit();
        return commit == null ? base : base + " · " + commit;
    }

    public String builtAt() {
        return time == null ? null : MINUTE_UTC.format(time);
    }

    public String commit() {
        return commit;
    }

    public String branch() {
        return branch;
    }

    /**
     * {@code [<version>]} for a release, {@code [Unreleased]} for a snapshot;
     * null when the jar carries no changelog.
     */
    public String changelogSection() {
        return changelog == null || version() == null ? null : section(changelog, version());
    }

    private static String readChangelog() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) loader = BuildInfo.class.getClassLoader();
        try (InputStream in = loader.getResourceAsStream("META-INF/CHANGELOG.md")) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** One section of a Keep-a-Changelog file; the heading line is kept. */
    static String section(String changelog, String version) {
        String heading = version.endsWith("-SNAPSHOT") ? "## [Unreleased]" : "## [" + version + "]";
        String out = between(changelog, heading);
        // A release built by hand still has [Unreleased]: the release workflow does the renaming.
        if (out.isEmpty() && !version.endsWith("-SNAPSHOT")) {
            heading = "## [Unreleased]";
            out = between(changelog, heading);
        }
        if (out.isEmpty()) return heading + "\n\nNo such section in the changelog this build carries.";
        if (out.lines().skip(1).allMatch(String::isBlank)) {
            return out.strip() + "\n\nNo entries — nothing is written up for this build yet.";
        }
        return out.strip();
    }

    /** The heading line and everything up to the next version heading; empty when absent. */
    private static String between(String changelog, String heading) {
        StringBuilder out = new StringBuilder();
        boolean inside = false;
        for (String line : changelog.split("\\R")) {
            if (line.startsWith(heading)) {
                inside = true;
                out.append(line).append('\n');
            } else if (inside && line.startsWith("## [")) {
                break;
            } else if (inside) {
                out.append(line).append('\n');
            }
        }
        return out.toString();
    }
}
