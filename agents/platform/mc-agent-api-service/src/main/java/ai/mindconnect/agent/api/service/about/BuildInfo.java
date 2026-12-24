package ai.mindconnect.agent.api.service.about;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** What this server build is, for a version label and an About dialog, on the screens and over the API. */
public class BuildInfo {

    private static final DateTimeFormatter MINUTE_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private final String version;
    private final Instant time;
    private final String commit;
    private final String branch;
    private final String changelog;

    public BuildInfo(String version, Instant time, String commit, String branch) {
        this.version = version;
        this.time = time;
        this.commit = commit;
        this.branch = branch;
        this.changelog = readChangelog();
    }

    public boolean isKnown() {
        return version != null;
    }

    public String version() {
        return version;
    }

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

    public String changelogSection() {
        return changelog == null || version() == null ? null : changelogSectionOf(changelog, version());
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

    static String changelogSectionOf(String changelog, String version) {
        String heading = version.endsWith("-SNAPSHOT") ? "## [Unreleased]" : "## [" + version + "]";
        String out = headingAndBodyUntilNextVersion(changelog, heading);
        if (out.isEmpty() && !version.endsWith("-SNAPSHOT")) {
            heading = "## [Unreleased]";
            out = headingAndBodyUntilNextVersion(changelog, heading);
        }
        if (out.isEmpty()) return heading + "\n\nNo such section in the changelog this build carries.";
        if (out.lines().skip(1).allMatch(String::isBlank)) {
            return out.strip() + "\n\nNo entries — nothing is written up for this build yet.";
        }
        return out.strip();
    }

    private static String headingAndBodyUntilNextVersion(String changelog, String heading) {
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
