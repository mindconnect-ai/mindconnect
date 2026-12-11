package ai.mindconnect.agent.tools.workflow;

import java.util.Optional;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.workflow.execution.ThreadHandOver;

/**
 * The scope a workflow run works in, taken along where the engine moves work to another thread — a
 * parallel for-each's iterations: the scope of the run's thread, read when the work is handed over, and
 * bound on the thread that does it. A thread does not inherit a scope bound for a body.
 */
public final class ScopeHandOver {

    private ScopeHandOver() {
    }

    /** The hand-over in {@code scope}'s scopes; none where the host has no supplier. */
    public static ThreadHandOver of(Optional<ScopeSupplier> scope) {
        return scope.<ThreadHandOver>map(supplier -> body -> {
            Scope current = supplier.get();
            return () -> supplier.runIn(current, body);
        }).orElse(ThreadHandOver.NONE);
    }
}
