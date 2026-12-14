package ai.mindconnect.agent.scope;

import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A scope fixed for the life of a library still lets a body run in another — for a user, or as the system —
 * on its own thread, not on the threads it starts, and restores the fixed one after.
 */
class FixedScopeSupplierTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");

    @Test
    void a_body_runs_in_the_scope_it_is_given_and_the_fixed_one_is_back_after() throws Exception {
        ScopeSupplier scope = ScopeSupplier.fixed(ACME);

        assertThat(scope.callIn(Scope.of(ACME, ANNA), () -> scope.get().user())).isEqualTo(ANNA);
        AtomicReference<Scope> seen = new AtomicReference<>();
        scope.runIn(Scope.of(ACME, ANNA), () -> scope.runIn(Scope.system(ACME), () -> seen.set(scope.get())));
        assertThat(seen.get()).isEqualTo(Scope.system(ACME));
        assertThat(scope.get()).isEqualTo(Scope.system(ACME));
        assertThatThrownBy(() -> scope.runIn(Scope.of(ACME, ANNA), () -> {
            throw new IllegalStateException("failed");
        })).hasMessage("failed");
        assertThat(scope.get()).isEqualTo(Scope.system(ACME));
    }

    @Test
    void a_thread_started_in_a_system_body_does_not_run_as_the_system() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(ACME, ANNA));
        AtomicReference<Scope> seen = new AtomicReference<>();

        scope.runAsSystem(() -> startAndJoin(() -> seen.set(scope.get())));

        assertThat(seen.get()).as("the fixed scope, not the body's").isEqualTo(Scope.of(ACME, ANNA));
    }

    @Test
    void a_thread_started_in_a_users_body_works_in_the_fixed_scope() {
        ScopeSupplier scope = ScopeSupplier.fixed(ACME);
        AtomicReference<Scope> seen = new AtomicReference<>();

        scope.runIn(Scope.of(ACME, ANNA), () -> startAndJoin(() -> seen.set(scope.get())));

        assertThat(seen.get()).isEqualTo(Scope.system(ACME));
    }

    @Test
    void fixed_suppliers_are_equal_by_the_scope_they_fix() {
        ScopeSupplier.Fixed fixed = (ScopeSupplier.Fixed) ScopeSupplier.fixed(ACME);

        assertThat(fixed).isEqualTo(ScopeSupplier.fixed(Scope.system(ACME))).hasSameHashCodeAs(ScopeSupplier.fixed(ACME));
        assertThat(fixed).isNotEqualTo(ScopeSupplier.fixed(Scope.of(ACME, ANNA)));
        AtomicReference<Scope> fixedInTheBody = new AtomicReference<>();
        fixed.runIn(Scope.of(ACME, ANNA), () -> fixedInTheBody.set(fixed.scope()));
        assertThat(fixedInTheBody.get()).isEqualTo(Scope.system(ACME));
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

    @Test
    void the_system_is_the_current_namespace_marked_as_the_system() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(ACME, ANNA));

        assertThat(scope.callAsSystem(scope::get)).isEqualTo(Scope.system(ACME));
        AtomicReference<Scope> seen = new AtomicReference<>();
        scope.runAsSystem(() -> seen.set(scope.get()));
        assertThat(seen.get()).isEqualTo(Scope.system(ACME));
        assertThat(scope.get().user()).isEqualTo(ANNA);
    }
}
