package ai.mindconnect.agent.host.namespace;

import java.util.Optional;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The namespace an API client names in the address: {@code /ns/{namespace}/api/v1/…} is {@code /api/v1/…} in
 * namespace {@code {namespace}}. A prefix, not the first segment, so a namespace called {@code api} cannot shadow
 * the server's own routes; the address at all, because an OpenAI-compatible client configures a base URL and
 * nothing else.
 *
 * @param namespace the namespace the prefix names
 * @param rest      the path behind the prefix, {@code /} when nothing follows
 */
public record NamespacePathPrefix(Namespace namespace, String rest) {

    /** The prefix, without trailing slash. */
    public static final String PREFIX = "/ns";

    /** The prefix of {@code path}; empty where it has none or names no well-formed namespace id. */
    public static Optional<NamespacePathPrefix> of(String path) {
        if (!path.startsWith(PREFIX + "/")) {
            return Optional.empty();
        }
        int end = path.indexOf('/', PREFIX.length() + 1);
        String id = end < 0 ? path.substring(PREFIX.length() + 1) : path.substring(PREFIX.length() + 1, end);
        if (!NamespaceService.ID.matcher(id).matches()) {
            return Optional.empty();
        }
        return Optional.of(new NamespacePathPrefix(new Namespace(id), end < 0 ? "/" : path.substring(end)));
    }
}
