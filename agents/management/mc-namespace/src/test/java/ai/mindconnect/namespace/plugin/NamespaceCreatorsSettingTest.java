package ai.mindconnect.namespace.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.service.NamespaceGrants;

/** How {@code namespace-creators} reads: empty is nobody, {@code *} everybody, else the listed people. */
class NamespaceCreatorsSettingTest {

    @Test
    void empty_lets_nobody_create() {
        NamespaceGrants grants = NamespacePlugin.grants("", NamespacePlugin.CREATORS.defaultValue(), "@acme.com");

        assertThat(grants.everyoneCreates()).isFalse();
        assertThat(grants.creators()).isEmpty();
    }

    @Test
    void a_star_lets_everybody_and_names_are_qualified() {
        assertThat(NamespacePlugin.grants("", " * ", "@acme.com").everyoneCreates()).isTrue();
        assertThat(NamespacePlugin.grants("", "david, eve@other.org", "@acme.com").creators())
                .containsExactly(Email.of("david@acme.com"), Email.of("eve@other.org"));
    }
}
