package ai.mindconnect.agent.host.workflow;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.workflow.admin.run.RunCheck;

/**
 * What starting a stored workflow's run asks of whoever the request runs for — from the admin UI or the REST API
 * alike, a run or a resume: {@link AccessAction#USE} on the workflow, as the tool {@code workflow_<id>} does;
 * where no guard is installed, or the work is the system's, nothing is asked. Which runs one sees and deletes
 * the registry's {@code WorkflowInstanceRepository} says, checked by the access plugin.
 */
public final class AccessRunCheck implements RunCheck {

    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<UserId>> user;

    /** @param user whom the request runs for; empty for the system */
    public AccessRunCheck(Supplier<Optional<AccessGuard>> guard, Supplier<Optional<UserId>> user) {
        this.guard = guard;
        this.user = user;
    }

    /** @throws AccessDeniedException if whoever the request runs for may not use the workflow */
    @Override
    public void require(String workflowId) {
        guard.get().ifPresent(found -> found.require(AccessAction.USE, AccessResource.Workflow.of(workflowId)));
    }

    @Override
    public String caller() {
        return user.get().map(UserId::value).orElse(null);
    }
}
