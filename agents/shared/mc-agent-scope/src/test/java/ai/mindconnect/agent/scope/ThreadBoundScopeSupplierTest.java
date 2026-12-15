package ai.mindconnect.agent.scope;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThreadBoundScopeSupplierTest {

    private static final Scope ACME = Scope.of(new Namespace("acme"));
    private static final Scope OTHER = Scope.of(new Namespace("other"));

    @Test
    void strictFailsWhenNothingIsBound() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();

        assertThatThrownBy(scope::get)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No scope is bound");
    }

    @Test
    void theHomeAnswersWhenNothingIsBound() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.local());

        assertThat(scope.get()).isEqualTo(Scope.local());
        assertThat(scope.namespace()).isEqualTo(Namespace.DEFAULT);
        assertThat(scope.isBound()).isFalse();
    }

    @Test
    void runInBindsForTheBodyAndRestoresAfter() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();

        Scope seen = scope.runIn(ACME, () -> {
            assertThat(scope.isBound()).isTrue();
            return scope.get();
        });

        assertThat(seen).isEqualTo(ACME);
        assertThat(scope.isBound()).isFalse();
    }

    @Test
    void nestedRunInRestoresTheOuterBinding() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();

        scope.runIn(ACME, () -> {
            scope.runIn(OTHER, () -> assertThat(scope.get()).isEqualTo(OTHER));
            assertThat(scope.get()).isEqualTo(ACME);
        });
    }

    @Test
    void bindingIsRestoredEvenWhenTheBodyThrows() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(Scope.local());

        assertThatThrownBy(() -> scope.runIn(ACME, () -> {
            throw new IllegalArgumentException("boom");
        })).isInstanceOf(IllegalArgumentException.class);

        assertThat(scope.get()).isEqualTo(Scope.local());
    }

    @Test
    void aThreadStartedWhileBoundDoesNotInheritTheBinding() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        AtomicReference<Boolean> boundOnChild = new AtomicReference<>();

        scope.runIn(ACME, () -> join(Thread.ofVirtual().start(() -> boundOnChild.set(scope.isBound()))));

        assertThat(boundOnChild.get()).isFalse();
    }

    @Test
    void aPoolThreadCreatedWhileBoundRunsALaterUnboundTaskUnbound() throws Exception {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        AtomicReference<Boolean> boundLater = new AtomicReference<>();

        // The pool makes its thread here, inside ACME's binding.
        scope.runIn(ACME, () -> {
            try {
                pool.submit(() -> { }).get();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        pool.submit(() -> boundLater.set(scope.isBound())).get();
        pool.shutdown();

        assertThat(boundLater.get()).as("the pool thread keeps no request's scope").isFalse();
    }

    @Test
    void aThreadStartedBeforeTheBindingStaysUnbound() throws Exception {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        pool.submit(() -> { }).get();                                    // the pool thread exists, unbound
        AtomicReference<Boolean> boundOnPool = new AtomicReference<>();

        scope.runIn(ACME, () -> {
            try {
                pool.submit(() -> boundOnPool.set(scope.isBound())).get();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        pool.shutdown();

        assertThat(boundOnPool.get()).isFalse();
    }

    @Test
    void aPerTaskExecutorRunsInTheSubmittersScopeOnlyWhenHandedIt() throws Exception {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        java.util.concurrent.ExecutorService perTask = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        AtomicReference<Scope> seen = new AtomicReference<>();
        AtomicReference<Boolean> boundUnhanded = new AtomicReference<>();

        scope.runIn(ACME, () -> {
            try {
                perTask.submit(() -> boundUnhanded.set(scope.isBound())).get();
                perTask.submit(scope.wrap(() -> seen.set(scope.get()))).get();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        assertThat(boundUnhanded.get()).isFalse();
        assertThat(seen.get()).isEqualTo(ACME);
    }

    @Test
    void wrapCarriesTheBindingAcrossAThreadHop() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        AtomicReference<Scope> seenOnOtherThread = new AtomicReference<>();

        scope.runIn(ACME, () -> join(Thread.ofVirtual().start(scope.wrap(() -> seenOnOtherThread.set(scope.get())))));

        assertThat(seenOnOtherThread.get()).isEqualTo(ACME);
    }

    @Test
    void callInLetsCheckedExceptionsThrough() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();

        assertThatThrownBy(() -> scope.callIn(ACME, () -> {
            throw new java.io.IOException("disk");
        })).isInstanceOf(java.io.IOException.class);
        assertThat(scope.isBound()).isFalse();
    }

    private static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
    @Test
    void aBindListenerSeesEachEntryIntoANamespaceWithTheScopeAlreadyBound() throws Exception {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        List<String> entries = new ArrayList<>();
        scope.onBind(entered -> entries.add(entered.namespace().value() + "=" + scope.namespace().value()));

        scope.runIn(ACME, () -> {
            scope.runIn(ACME, () -> { });              // stays in acme: no new entry
            scope.runIn(OTHER, () -> { });             // enters other
        });
        scope.callIn(ACME, () -> "done");

        assertThat(entries).containsExactly("acme=acme", "other=other", "acme=acme");
    }

    @Test
    void aFailingBindListenerFailsTheWorkAndLeavesNothingBound() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        scope.onBind(entered -> { throw new IllegalStateException("broken"); });

        assertThatThrownBy(() -> scope.runIn(ACME, () -> { })).hasMessage("broken");
        assertThat(scope.isBound()).isFalse();
    }
}
