package ai.mindconnect.agent.api.rest.controller;

import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;

/**
 * A guard that goes by an LLM config's, a skill's or a workflow's name: the {@code hidden} ones are neither
 * read nor used nor managed, the {@code unusable} ones read but not used; everything else is allowed.
 */
record NameRuleGuard(Set<String> hidden, Set<String> unusable) implements AccessGuard {

    @Override
    public boolean allows(AccessAction action, AccessResource what) {
        String name = switch (what) {
            case AccessResource.LlmConfig config -> config.name();
            case AccessResource.Skill skill -> skill.name();
            case AccessResource.Workflow workflow -> workflow.id();
            default -> null;
        };
        return name == null || !hidden.contains(name) && (action != AccessAction.USE || !unusable.contains(name));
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
