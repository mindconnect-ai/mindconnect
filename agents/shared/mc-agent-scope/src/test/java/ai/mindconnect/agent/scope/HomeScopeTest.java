package ai.mindconnect.agent.scope;

import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The one supplier with a home scope answers the home where nothing is bound and the bound scope inside
 * {@code runIn}, restores the home after, and hands a binding on to the threads it starts; without a
 * home an unbound thread fails.
 */
class HomeScopeTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");

    @Test
    void the_home_acts_unbound_and_the_bound_scope_inside_run_in() throws Exception {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(ACME);
        AtomicReference<Scope> seen = new AtomicReference<>();

        assertThat(scope.get()).isEqualTo(Scope.system(ACME));
        assertThat(scope.home()).contains(Scope.system(ACME));
        scope.runIn(Scope.of(ACME, ANNA), () -> seen.set(scope.get()));
        assertThat(seen.get()).isEqualTo(Scope.of(ACME, ANNA));
        assertThat(scope.callIn(Scope.of(ACME, ANNA), () -> scope.get().user())).isEqualTo(ANNA);
        assertThat(scope.get()).as("restored after").isEqualTo(Scope.system(ACME));
        assertThatThrownBy(() -> scope.runIn(Scope.of(ACME, ANNA), () -> {
            throw new IllegalStateException("failed");
        })).hasMessage("failed");
        assertThat(scope.get()).isEqualTo(Scope.system(ACME));
        assertThat(scope.isBound()).isFalse();
    }

    @Test
    void a_thread_started_while_bound_works_in_the_home_scope_unless_it_is_handed_the_binding() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(ACME);
        AtomicReference<Scope> seen = new AtomicReference<>();
        AtomicReference<Scope> handedOver = new AtomicReference<>();

        scope.runIn(Scope.of(ACME, ANNA), () -> {
            startAndJoin(() -> seen.set(scope.get()));
            startAndJoin(scope.wrap(() -> handedOver.set(scope.get())));
        });

        assertThat(seen.get()).isEqualTo(Scope.system(ACME));
        assertThat(handedOver.get()).isEqualTo(Scope.of(ACME, ANNA));
    }

    @Test
    void a_strict_supplier_fails_an_unbound_thread() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();

        assertThat(scope.home()).isEmpty();
        assertThatThrownBy(scope::get).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No scope is bound");
    }

    @Test
    void the_system_is_the_current_namespace_marked_as_the_system() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.of(ACME, ANNA));

        assertThat(scope.callAsSystem(scope::get)).isEqualTo(Scope.system(ACME));
        assertThat(scope.get().user()).isEqualTo(ANNA);
    }

    private static void startAndJoin(Runnable body) {
        Thread thread = new Thread(body);
        thread.start();
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
