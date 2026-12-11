package ai.mindconnect.agent.starter.workflow;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.workflow.admin.run.RunCheck;

/**
 * Starting a stored workflow — a run or a resume, from the admin UI or the REST API — needs
 * {@link AccessAction#USE} on it, for whoever the request runs for, as the tool {@code workflow_<id>} does;
 * where no guard is installed nothing is asked.
 */
final class AccessRunCheck implements RunCheck {

    private final Supplier<Optional<AccessGuard>> guard;

    AccessRunCheck(Supplier<Optional<AccessGuard>> guard) {
        this.guard = guard;
    }

    /** @throws AccessDeniedException if whoever the request runs for may not use the workflow */
    @Override
    public void require(String workflowId) {
        guard.get().ifPresent(found -> found.require(AccessAction.USE, AccessResource.Workflow.of(workflowId)));
    }
}
