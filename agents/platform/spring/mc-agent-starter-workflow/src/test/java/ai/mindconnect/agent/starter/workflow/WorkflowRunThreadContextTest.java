package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A workflow run started from the admin screens acts for the signed-in user:
 * its tool steps resolve their tools for them, so a {@code mail_list} step
 * finds their mailboxes. It used to run as the workflow user — "No account of
 * this kind is connected" — because only the namespace was carried along.
 */
class WorkflowRunThreadContextTest {

    private static final Namespace NS = new Namespace("team");
    private static final UserId DAVID = UserId.of("david");

    private final ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.strict();
    private final RunThreadContext context =
            new NamespacedWorkflowStoresAutoConfiguration.AdminRuns().workflowRunThreadContext(scope);

    @Test
    void aStreamedRunWorksInTheRequestsNamespaceAndActsForItsUser() {
        AtomicReference<Scope> seenScope = new AtomicReference<>();
        AtomicReference<Optional<ToolCallScope>> seenCaller = new AtomicReference<>();
        // Wrapped while the request is bound, run after it is gone — as the stream's executor does.
        Runnable carried = scope.runIn(Scope.of(NS, DAVID), () -> context.carry(() -> {
            seenScope.set(scope.get());
            seenCaller.set(new WorkflowCaller(scope).of(null));
        }));

        carried.run();

        assertThat(seenScope.get()).isEqualTo(Scope.of(NS, DAVID));
        assertThat(seenCaller.get()).flatMap(ToolCallScope::userId).contains(DAVID);
        assertThat(new WorkflowCaller(scope).of(null)).isEmpty();
    }

    @Test
    void aRunOnTheRequestThreadActsForItsUserToo() {
        Optional<UserId> caller = scope.runIn(Scope.of(NS, DAVID),
                () -> context.call(() -> new WorkflowCaller(scope).of(null).flatMap(ToolCallScope::userId)));

        assertThat(caller).contains(DAVID);
    }

    @Test
    void aRequestWithoutAUserStartsARunOnNobodysBehalf() {
        Optional<ToolCallScope> caller = scope.runIn(Scope.of(NS),
                () -> context.call(() -> new WorkflowCaller(scope).of(null)));

        assertThat(caller).isEmpty();
    }

    @Test
    void theCallerTheRunCarriesWins() {
        ToolCallScope session = ToolCallScope.detached(UserId.of("uploader"));

        Optional<UserId> caller = scope.runIn(Scope.of(NS, DAVID),
                () -> context.call(() -> new WorkflowCaller(scope).of(session).flatMap(ToolCallScope::userId)));

        assertThat(caller).contains(UserId.of("uploader"));
    }

    @Test
    void anUnboundThreadIsNobodyEvenWithAFallbackScope() {
        ThreadBoundScopeSupplier withFallback = ThreadBoundScopeSupplier.withFallback(Scope.of(NS, DAVID));
        RunThreadContext unbound =
                new NamespacedWorkflowStoresAutoConfiguration.AdminRuns().workflowRunThreadContext(withFallback);

        assertThat(unbound.call(() -> new WorkflowCaller(withFallback).of(null))).isEmpty();
    }

    @Test
    void aFixedScopeWithAUserActsForThem() {
        ScopeSupplier fixedScope = ScopeSupplier.fixed(Scope.of(NS, DAVID));
        RunThreadContext fixed = new NamespacedWorkflowStoresAutoConfiguration.AdminRuns()
                .workflowRunThreadContext(fixedScope);

        assertThat(fixed.call(() -> new WorkflowCaller(fixedScope).of(null).flatMap(ToolCallScope::userId)))
                .contains(DAVID);
    }
}
