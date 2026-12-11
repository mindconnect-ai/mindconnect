package ai.mindconnect.agent.starter.workflow;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.workflow.admin.run.RunCheck;

/**
 * What a stored workflow's runs ask of whoever the request runs for — from the admin UI or the REST API
 * alike; where no guard is installed, or the work is the system's, nothing is asked:
 * <ul>
 *   <li>starting one, a run or a resume, needs {@link AccessAction#USE} on the workflow, as the tool
 *       {@code workflow_<id>} does;</li>
 *   <li>seeing a run needs {@link AccessAction#READ} on the workflow, and the run being the caller's own or
 *       the caller overseeing the namespace's sessions; a run started for nobody only the overseers and those
 *       who may {@link AccessAction#MANAGE manage} the workflow see;</li>
 *   <li>deleting a run it may see needs the run being its own, or {@code MANAGE} on the workflow; one started
 *       for nobody the overseers may delete too;</li>
 *   <li>a run kept before runs named their stored workflow is known only by the workflow's name, which may
 *       be another workflow's id: only the overseers see, delete and resume it.</li>
 * </ul>
 */
final class AccessRunCheck implements RunCheck {

    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<UserId>> user;

    /** @param user whom the request runs for; empty for the system */
    AccessRunCheck(Supplier<Optional<AccessGuard>> guard, Supplier<Optional<UserId>> user) {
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

    @Override
    public boolean reads(String workflowId, String startedBy) {
        Optional<AccessGuard> found = guard.get();
        Optional<UserId> caller = user.get();
        if (found.isEmpty() || caller.isEmpty()) {
            return true;
        }
        if (workflowId == null) {
            return oversees(found.get());
        }
        AccessResource workflow = AccessResource.Workflow.of(workflowId);
        if (!found.get().allows(AccessAction.READ, workflow)) {
            return false;
        }
        return startedBy != null
                ? startedBy.equals(caller.get().value()) || oversees(found.get())
                : oversees(found.get()) || found.get().allows(AccessAction.MANAGE, workflow);
    }

    /** @throws AccessDeniedException if whoever the request runs for may not delete the run */
    @Override
    public void requireDelete(String workflowId, String startedBy) {
        Optional<AccessGuard> found = guard.get();
        Optional<UserId> caller = user.get();
        if (found.isEmpty() || caller.isEmpty()) {
            return;
        }
        if (workflowId == null) {
            found.get().require(AccessAction.READ, AccessResource.Session.any());
            return;
        }
        boolean own = startedBy != null && startedBy.equals(caller.get().value());
        if (own || startedBy == null && oversees(found.get())) {
            return;
        }
        found.get().require(AccessAction.MANAGE, AccessResource.Workflow.of(workflowId));
    }

    /** Whether the caller oversees the namespace: may read every user's sessions. */
    private static boolean oversees(AccessGuard guard) {
        return guard.allows(AccessAction.READ, AccessResource.Session.any());
    }
}
