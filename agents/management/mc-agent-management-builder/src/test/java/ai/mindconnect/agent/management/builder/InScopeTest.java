package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** A wrapper is equal to itself alone, hashes by identity and names scope and service; the rest goes to the service. */
class InScopeTest {

    interface Greeter {
        String greet(String name);

        default String greetAll() {
            return greet("all");
        }
    }

    private static final Scope ACME = Scope.of(new Namespace("acme"));

    private final Greeter service = new Greeter() {
        @Override
        public String greet(String name) {
            return "Hello " + name;
        }

        @Override
        public String toString() {
            return "greeter";
        }
    };

    @Test
    void equals_and_hash_code_are_the_wrappers_own_to_string_names_scope_and_service() {
        ScopeSupplier supplier = ScopeSupplier.withHome(ACME);
        Greeter wrapped = InScope.of(Greeter.class, service, supplier, ACME);
        Greeter other = InScope.of(Greeter.class, service, supplier, ACME);

        assertThat(wrapped).isEqualTo(wrapped).isNotEqualTo(other).isNotEqualTo(service);
        assertThat(wrapped.hashCode()).isEqualTo(System.identityHashCode(wrapped));
        assertThat(wrapped.toString()).isEqualTo("InScope(" + ACME + ", greeter)");
    }

    @Test
    void the_interfaces_methods_default_ones_too_go_to_the_service() {
        Greeter wrapped = InScope.of(Greeter.class, service, ScopeSupplier.withHome(ACME), ACME);

        assertThat(wrapped.greet("Ada")).isEqualTo("Hello Ada");
        assertThat(wrapped.greetAll()).isEqualTo("Hello all");
    }
}
