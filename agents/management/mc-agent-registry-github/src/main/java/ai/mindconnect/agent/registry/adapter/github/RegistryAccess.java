package ai.mindconnect.agent.registry.adapter.github;

import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistrySource;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the operator lets a registry source reach: the hosts it may be read from and the
 * environment variables it may name as its token.
 *
 * <p>A source is written by a namespace admin, the hosts and variables by whoever runs the
 * installation; without this a source could send any variable of the process to any host.
 *
 * @param hosts          hosts a registry may be read from, over https only
 * @param tokenVariables environment variables a source may name as its token
 */
public record RegistryAccess(Set<String> hosts, Set<String> tokenVariables) {

    /** The host the client reads github.com repositories from. */
    public static final String GITHUB_RAW_HOST = URI.create(RegistrySource.GITHUB_RAW_BASE_URL).getHost();

    public RegistryAccess {
        hosts = hosts.stream().map(host -> host.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        tokenVariables = Set.copyOf(tokenVariables);
    }

    /** github.com only, and no token variable. */
    public static RegistryAccess defaults() {
        return new RegistryAccess(Set.of(GITHUB_RAW_HOST), Set.of());
    }

    /** A comma-separated list as a setting holds it; blank entries are left out. */
    static List<String> list(String text) {
        return Arrays.stream(text.split(",")).map(String::strip).filter(value -> !value.isEmpty()).toList();
    }

    /**
     * Refuses a source that is about to be saved and could not be read.
     *
     * @param stored the source kept under the same id, or {@code null}: a token variable it
     *               already named is not checked again, so a source saved before the allow-list
     *               existed can still be edited or disabled
     */
    void checkSaved(RegistrySource source, RegistrySource stored) {
        checkUrl(URI.create(source.baseUrl()));
        String variable = source.tokenEnvVar();
        if (variable == null || tokenVariables.contains(variable)) return;
        if (stored != null && Objects.equals(variable, stored.tokenEnvVar())) return;
        throw new RegistryException("Registry " + source.coordinates() + " may not read its token from '"
                + variable + "': the operator lists the allowed variables in "
                + "mindconnect." + GitHubRegistryClientPlugin.TOKEN_ENV_VARS.key());
    }

    /** Whether a source may read its token from {@code variable}. */
    boolean allowsToken(String variable) {
        return tokenVariables.contains(variable);
    }

    /**
     * Refuses a URL that is not https or whose host is not listed — a source's base URL and
     * every redirect it leads to.
     */
    void checkUrl(URI url) {
        String host = url.getHost() == null ? null : url.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(url.getScheme()) || host == null || !hosts.contains(host)) {
            throw new RegistryException("A registry may not be read from '" + url.getScheme() + "://"
                    + url.getHost() + "': only https from the hosts the operator lists in "
                    + "mindconnect." + GitHubRegistryClientPlugin.ALLOWED_HOSTS.key());
        }
    }
}
