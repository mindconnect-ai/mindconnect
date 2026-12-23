package ai.mindconnect.agent.host.namespace;

import java.util.Optional;

import ai.mindconnect.agent.scope.Namespace;

/** What the choice of a request's namespace reads off the request, whatever web framework received it. */
public interface ScopeRequest {

    /** The path inside the application, without a namespace prefix. */
    String path();

    /** The namespace of the {@code /ns/{namespace}} prefix the address carried, if it carried one. */
    Optional<Namespace> namespaceOfPath();

    /** The first value of a header, or null. */
    String header(String name);

    /** The host in the address bar, as the caller sees it. */
    String serverName();

    NamespaceChoice choice();
}
