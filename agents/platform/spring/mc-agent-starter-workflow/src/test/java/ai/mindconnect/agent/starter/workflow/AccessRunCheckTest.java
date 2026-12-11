package ai.mindconnect.agent.starter.workflow;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;

/** Starting a stored workflow needs USE on it, as its chat tool does; without a guard nothing is asked. */
class AccessRunCheckTest {

    /** Only {@code Workflow(open)} may be used. */
    private final AccessGuard openOnly = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return action == AccessAction.USE && what.equals(AccessResource.Workflow.of("open"));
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
    };

    @Test
    void a_workflow_runs_where_it_may_be_used() {
        AccessRunCheck check = new AccessRunCheck(() -> Optional.of(openOnly), () -> Optional.of(UserId.of("alice")));

        assertThatCode(() -> check.require("open")).doesNotThrowAnyException();
        assertThatThrownBy(() -> check.require("payroll")).isInstanceOf(AccessDeniedException.class);
        assertThatCode(() -> new AccessRunCheck(Optional::empty, Optional::empty).require("payroll")).doesNotThrowAnyException();
    }
}
