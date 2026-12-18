package ai.mindconnect.agent.admin.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin UI namespaces: who may create a namespace is the access guard's answer, and nobody without one. */
class NamespaceCreatorPolicyTest {

    private static final UserId ALICE = UserId.of("alice");

    @Test
    void without_the_runtimes_access_guard_nobody_may_create_a_namespace() {
        assertThat(NamespaceCreatorPolicy.asking(RegistryRuntime.empty()).includes(ALICE)).isFalse();
    }

    @Test
    void the_guard_decides_who_may_manage_a_namespace_to_be_created() {
        AccessGuard onlyAlice = new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return false;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return user.equals(ALICE) && action == AccessAction.MANAGE
                        && what.equals(AccessResource.Namespace.toBeCreated());
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        };
        NamespaceCreatorPolicy policy = NamespaceCreatorPolicy.asking(RegistryRuntime.offering(AccessGuard.class, onlyAlice));

        assertThat(policy.includes(ALICE)).isTrue();
        assertThat(policy.includes(UserId.of("bob"))).isFalse();
    }
}
