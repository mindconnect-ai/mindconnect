package ai.mindconnect.agent.host.namespace;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.scope.Namespace;

/** The {@code /ns/{namespace}} prefix: read off the address, with the path behind it. */
class NamespacePathPrefixTest {

    @Test
    void the_prefix_names_the_namespace_and_leaves_the_path_behind_it() {
        assertThat(NamespacePathPrefix.of("/ns/acme/api/sessions"))
                .contains(new NamespacePathPrefix(new Namespace("acme"), "/api/sessions"));
    }

    @Test
    void a_prefix_with_nothing_behind_it_is_the_root() {
        assertThat(NamespacePathPrefix.of("/ns/acme")).map(NamespacePathPrefix::rest).contains("/");
    }

    @Test
    void a_path_without_the_prefix_or_with_a_malformed_id_has_none() {
        assertThat(NamespacePathPrefix.of("/api/sessions")).isEmpty();
        assertThat(NamespacePathPrefix.of("/nsx/acme/api")).isEmpty();
        assertThat(NamespacePathPrefix.of("/ns/Not A Namespace/api")).isEmpty();
    }
}
