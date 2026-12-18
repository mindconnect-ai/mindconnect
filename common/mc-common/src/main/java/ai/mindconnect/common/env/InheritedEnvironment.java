package ai.mindconnect.common.env;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What a process this server starts for somebody else — an MCP server, a
 * {@code bash} command of the model — inherits from the environment of this
 * process: what a command needs to run and to reach the network, and nothing
 * else.
 *
 * <p>A child process inherits every variable of its parent unless told
 * otherwise. The parent here holds the database password, LLM keys and the
 * encryption secret; neither somebody else's code nor a model has any business
 * seeing any of it. What a started process does need arrives through its own
 * configuration, added after this, or through the extra names an operator
 * lets through.
 *
 * <p>Kept: finding the command, a home and a temp directory, locale and time
 * zone, proxies, and what the docker and podman CLIs read to find their
 * daemon. Names are compared ignoring case, because Windows spells {@code Path}
 * and {@code SystemRoot} as it pleases.
 *
 * @param extraNames names kept beyond the standard ones
 */
public record InheritedEnvironment(Set<String> extraNames) {

    private static final Set<String> KEPT = Set.of(
            // running a command at all
            "PATH", "HOME", "USER", "LOGNAME", "SHELL", "LANG", "TZ", "TMPDIR", "TMP", "TEMP",
            // Windows: without these a node or python process does not start
            "SYSTEMROOT", "WINDIR", "COMSPEC", "PATHEXT", "USERPROFILE", "APPDATA", "LOCALAPPDATA",
            "PROGRAMDATA", "PROGRAMFILES", "PROGRAMFILES(X86)",
            // reaching the network from behind a proxy
            "HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY", "ALL_PROXY",
            // where a user's tools keep their state
            "XDG_RUNTIME_DIR", "XDG_CONFIG_HOME", "XDG_CACHE_HOME", "XDG_DATA_HOME",
            // finding the container daemon
            "DOCKER_HOST", "DOCKER_CONTEXT", "DOCKER_CONFIG", "DOCKER_CERT_PATH", "DOCKER_TLS_VERIFY",
            "CONTAINER_HOST", "CONTAINER_SSHKEY", "CONTAINERS_CONF", "CONTAINERS_STORAGE_CONF");

    public InheritedEnvironment {
        extraNames = extraNames.stream().map(name -> name.toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The standard names only. */
    public static InheritedEnvironment standard() {
        return new InheritedEnvironment(Set.of());
    }

    /** The standard names and {@code extraNames}, which an operator lets through on purpose. */
    public static InheritedEnvironment of(Collection<String> extraNames) {
        return new InheritedEnvironment(Set.copyOf(extraNames));
    }

    /** Removes every variable a started process does not inherit. */
    public void trim(Map<String, String> environment) {
        environment.keySet().removeIf(name -> !kept(name));
    }

    public boolean kept(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return KEPT.contains(upper) || upper.startsWith("LC_") || extraNames.contains(upper);
    }
}
