package ai.mindconnect.namespace.access.check;

import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;

/**
 * A guard that goes by an LLM config's name or a workflow's id: the {@code hidden} ones are neither read nor
 * used, only the {@code managed} ones are managed; everything else is allowed.
 */
final class NameAccessGuard implements AccessGuard {

    private final Set<String> managed;
    private final Set<String> hidden;

    NameAccessGuard(Set<String> managed, Set<String> hidden) {
        this.managed = managed;
        this.hidden = hidden;
    }

    @Override
    public boolean allows(AccessAction action, AccessResource what) {
        String name = switch (what) {
            case AccessResource.LlmConfig config -> config.name();
            case AccessResource.Workflow workflow -> workflow.id();
            default -> null;
        };
        if (name == null || hidden.contains(name)) {
            return name == null;
        }
        return action != AccessAction.MANAGE || managed.contains(name);
    }

    @Override
    public boolean allows(UserId user, AccessAction action, AccessResource what) {
        return allows(action, what);
    }

    @Override
    public void require(AccessAction action, AccessResource what) {
        if (!allows(action, what)) {
            throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
        }
    }
}
