package ai.mindconnect.agent.management.workflow;

import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;

/**
 * On whose behalf a workflow step acts: the caller its run carries (an agent
 * tool, a chat upload); else the user of the request the run was started
 * from, whose scope the run's thread is bound to; else nobody. The tool a
 * step resolves is made for that caller, so a {@code mail_list} step started
 * from the admin screens finds the signed-in user's mailboxes.
 */
public final class WorkflowCaller {

    private final ScopeSupplier scope;

    /** @param scope who acts on the run's thread; {@code null} where the host has none */
    public WorkflowCaller(ScopeSupplier scope) {
        this.scope = scope;
    }

    /** {@code fromRun} when the run carries one, the request's user otherwise; empty for nobody. */
    public Optional<ToolCallScope> of(ToolCallScope fromRun) {
        if (fromRun != null) return Optional.of(fromRun);
        return requestUser().map(ToolCallScope::detached);
    }

    /** The request's user, else the home scope's; an unbound thread of a strict scope has none. */
    private Optional<UserId> requestUser() {
        if (scope == null) return Optional.empty();
        if (scope instanceof ThreadBoundScopeSupplier threadBound && !threadBound.isBound()
                && threadBound.home().isEmpty()) return Optional.empty();
        return scope.get().userIfAny();
    }
}
