package ai.mindconnect.agent.api.service.about;

/**
 * What the running server is: its build {@code version}, when it was {@code builtAt}, from which {@code commit}
 * and {@code branch}, and the {@code changelog} section of that version as Markdown. Each is absent where the
 * build does not carry it, all of them for a server started from an IDE.
 */
public record AboutView(String version, String builtAt, String commit, String branch, String changelog) {

    public static AboutView of(BuildInfo build) {
        return new AboutView(build.version(), build.builtAt(), build.commit(), build.branch(),
                build.changelogSection());
    }
}
