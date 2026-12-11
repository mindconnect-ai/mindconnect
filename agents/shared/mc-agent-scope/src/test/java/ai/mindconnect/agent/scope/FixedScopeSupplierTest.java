package ai.mindconnect.agent.scope;

import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A scope fixed for the life of a library still lets a body run in another — for a user, or as the system —
 * on its thread and the threads it starts, and restores the fixed one after.
 */
class FixedScopeSupplierTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");

    @Test
    void a_body_runs_in_the_scope_it_is_given_and_the_fixed_one_is_back_after() throws Exception {
        ScopeSupplier scope = ScopeSupplier.fixed(ACME);

        assertThat(scope.callIn(Scope.of(ACME, ANNA), () -> scope.get().user())).isEqualTo(ANNA);
        AtomicReference<Scope> seen = new AtomicReference<>();
        scope.runIn(Scope.of(ACME, ANNA), () -> scope.runIn(Scope.of(ACME), () -> seen.set(scope.get())));
        assertThat(seen.get()).isEqualTo(Scope.of(ACME));
        assertThat(scope.get()).isEqualTo(Scope.of(ACME));
        assertThatThrownBy(() -> scope.runIn(Scope.of(ACME, ANNA), () -> {
            throw new IllegalStateException("failed");
        })).hasMessage("failed");
        assertThat(scope.get()).isEqualTo(Scope.of(ACME));
    }

    @Test
    void a_thread_started_in_the_body_works_where_the_body_does() throws Exception {
        ScopeSupplier scope = ScopeSupplier.fixed(ACME);
        AtomicReference<Scope> seen = new AtomicReference<>();

        scope.runIn(Scope.of(ACME, ANNA), () -> {
            Thread thread = new Thread(() -> seen.set(scope.get()));
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });

        assertThat(seen.get().user()).isEqualTo(ANNA);
    }

    @Test
    void the_system_is_the_current_namespace_on_nobodys_behalf() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(ACME, ANNA));

        assertThat(scope.callAsSystem(scope::get)).isEqualTo(Scope.of(ACME));
        AtomicReference<Scope> seen = new AtomicReference<>();
        scope.runAsSystem(() -> seen.set(scope.get()));
        assertThat(seen.get()).isEqualTo(Scope.of(ACME));
        assertThat(scope.get().user()).isEqualTo(ANNA);
    }
}
