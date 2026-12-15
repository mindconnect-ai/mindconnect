package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessResource.McpServer.Transport;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

import static ai.mindconnect.agent.access.domain.AccessAction.DELETE;
import static ai.mindconnect.agent.access.domain.AccessAction.MANAGE;
import static ai.mindconnect.agent.access.domain.AccessAction.READ;
import static ai.mindconnect.agent.access.domain.AccessAction.USE;
import static ai.mindconnect.agent.access.domain.AccessAction.WRITE;

/** Each row of the default rules' table, as the permissions guide states it. */
class DefaultAccessRulesTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final AccessPrincipal SYSTEM = AccessPrincipal.of(Scope.system(ACME));
    private static final AccessPrincipal OWNER = AccessPrincipal.of(Scope.of(ACME, ANNA));
    private static final AccessPrincipal USER = AccessPrincipal.of(Scope.of(ACME, UserId.of("ben")));
    private static final AccessPrincipal ADMIN = AccessPrincipal.of(Scope.of(ACME, UserId.of("carol")),
            Set.of(AccessPrincipal.NAMESPACE_MANAGER, AccessPrincipal.NAMESPACE_OVERSEER));
    private static final AccessPrincipal MANAGER = AccessPrincipal.of(Scope.of(ACME, UserId.of("max")),
            Set.of(AccessPrincipal.NAMESPACE_MANAGER));
    private static final AccessPrincipal OVERSEER = AccessPrincipal.of(Scope.of(ACME, UserId.of("olga")),
            Set.of(AccessPrincipal.NAMESPACE_OVERSEER));
    private static final AccessPrincipal INSTALLATION_ADMIN = AccessPrincipal.of(Scope.of(ACME, UserId.of("ida")),
            Set.of(AccessPrincipal.INSTALLATION_ADMIN));
    private static final AccessResource.Session ANNAS = AccessResource.Session.of(SessionId.of("s-1"), ANNA);

    private final AccessPolicy policy = new RuleAccessPolicy(DefaultAccessRules.of(false), java.util.List.of());
    private final AccessPolicy adminsWrite = new RuleAccessPolicy(DefaultAccessRules.of(true), java.util.List.of());

    private static boolean[] each(AccessPolicy policy, AccessPrincipal who, AccessResource what) {
        AccessAction[] actions = AccessAction.values();
        boolean[] allowed = new boolean[actions.length];
        for (int i = 0; i < actions.length; i++) {
            allowed[i] = policy.allows(who, actions[i], what);
        }
        return allowed;
    }

    /** READ, USE, WRITE, DELETE, MANAGE, in the order of {@link AccessAction}. */
    private static boolean[] actions(boolean read, boolean use, boolean write, boolean delete, boolean manage) {
        return new boolean[] {read, use, write, delete, manage};
    }

    @Test
    void the_system_may_do_anything() {
        assertThat(each(policy, SYSTEM, ANNAS)).containsExactly(actions(true, true, true, true, true));
        assertThat(each(policy, SYSTEM, AccessResource.McpServer.of("shell", Transport.PROCESS)))
                .containsExactly(actions(true, true, true, true, true));
    }

    @Test
    void nobody_may_do_nothing_and_lists_nothing() {
        AccessPrincipal nobody = AccessPrincipal.of(Scope.of(ACME));

        assertThat(nobody.isSystem()).isFalse();
        assertThat(each(policy, nobody, ANNAS)).containsExactly(actions(false, false, false, false, false));
        assertThat(each(policy, nobody, AccessResource.Agent.of("helper")))
                .containsExactly(actions(false, false, false, false, false));
        assertThat(each(policy, nobody, AccessResource.Namespace.of("acme")))
                .containsExactly(actions(false, false, false, false, false));
        assertThat(each(policy, nobody, AccessResource.Namespace.toBeCreated()))
                .containsExactly(actions(false, false, false, false, false));
        for (AccessAction action : AccessAction.values()) {
            assertThat(policy.filterFor(nobody, action, AccessResource.Agent.class))
                    .isEqualTo(ai.mindconnect.agent.access.domain.AccessFilter.none());
            assertThat(policy.filterFor(nobody, action, AccessResource.Session.class))
                    .isEqualTo(ai.mindconnect.agent.access.domain.AccessFilter.none());
        }
    }

    @Test
    void the_owner_does_everything_with_their_own_sessions() {
        assertThat(each(policy, OWNER, ANNAS)).containsExactly(actions(true, true, true, true, true));
        assertThat(policy.allows(OWNER, WRITE, AccessResource.Session.ofOwner(ANNA))).isTrue();
    }

    @Test
    void another_user_does_nothing_with_a_session_that_is_not_theirs() {
        assertThat(each(policy, USER, ANNAS)).containsExactly(actions(false, false, false, false, false));
        assertThat(policy.allows(USER, READ, AccessResource.Session.any())).isFalse();
    }

    @Test
    void the_namespace_admin_reads_and_deletes_another_users_session_and_writes_it_only_with_the_setting() {
        assertThat(each(policy, ADMIN, ANNAS)).containsExactly(actions(true, false, false, true, false));
        assertThat(policy.allows(ADMIN, READ, AccessResource.Session.any())).isTrue();
        assertThat(each(adminsWrite, ADMIN, ANNAS)).containsExactly(actions(true, true, true, true, false));
    }

    @Test
    void the_overseer_oversees_the_others_sessions_and_the_manager_does_not() {
        assertThat(each(policy, OVERSEER, ANNAS)).containsExactly(actions(true, false, false, true, false));
        assertThat(each(policy, MANAGER, ANNAS)).containsExactly(actions(false, false, false, false, false));
        assertThat(policy.allows(MANAGER, READ, AccessResource.Session.any())).isFalse();
    }

    @Test
    void the_manager_shapes_the_configuration_and_the_overseer_does_not() {
        AccessResource.Agent agent = AccessResource.Agent.of("assistant");
        assertThat(each(policy, MANAGER, agent)).containsExactly(actions(true, true, true, true, true));
        assertThat(each(policy, OVERSEER, agent)).containsExactly(actions(true, true, false, false, false));
    }

    @Test
    void the_installation_admin_may_what_a_namespace_admin_may() {
        assertThat(each(policy, INSTALLATION_ADMIN, ANNAS)).containsExactly(actions(true, false, false, true, false));
        assertThat(each(policy, INSTALLATION_ADMIN, AccessResource.Skill.of("pdf")))
                .containsExactly(actions(true, true, true, true, true));
    }

    @Test
    void every_user_reads_and_uses_what_the_namespace_shares_and_only_its_admins_shape_it() {
        for (AccessResource shared : new AccessResource[] {AccessResource.Agent.of("assistant"),
                AccessResource.Tool.of("search").withGroup("web"),
                AccessResource.Skill.of("pdf"), AccessResource.McpServer.of("wiki", Transport.REMOTE),
                AccessResource.LlmConfig.of("opus"), AccessResource.Workflow.of("payroll"),
                AccessResource.Namespace.of("acme")}) {
            assertThat(each(policy, USER, shared)).as("a user and %s", shared)
                    .containsExactly(actions(true, true, false, false, false));
            assertThat(each(policy, ADMIN, shared)).as("an admin and %s", shared)
                    .containsExactly(actions(true, true, true, true, true));
        }
    }

    @Test
    void every_user_also_writes_into_a_knowledge_base_and_only_its_managers_create_and_delete_it() {
        AccessResource.VectorStore handbook = AccessResource.VectorStore.of("handbook");

        assertThat(each(policy, USER, handbook)).containsExactly(actions(true, true, true, false, false));
        assertThat(each(policy, MANAGER, handbook)).containsExactly(actions(true, true, true, true, true));
    }

    @Test
    void an_mcp_server_that_runs_on_the_host_is_managed_by_the_installation_admins_alone() {
        for (Transport transport : new Transport[] {Transport.PROCESS, Transport.DOCKER}) {
            AccessResource.McpServer server = AccessResource.McpServer.of("shell", transport);

            assertThat(policy.allows(ADMIN, MANAGE, server)).isFalse();
            assertThat(policy.allows(USER, MANAGE, server)).isFalse();
            assertThat(policy.allows(INSTALLATION_ADMIN, MANAGE, server)).isTrue();
            assertThat(policy.allows(USER, USE, server)).isTrue();
        }
        assertThat(policy.allows(MANAGER, MANAGE, AccessResource.McpServer.of("wiki"))).as("how it runs not told")
                .isTrue();
    }

    @Test
    void a_store_with_an_owner_answers_to_its_owner_alone_admins_included() {
        AccessResource.VectorStore chatStore = AccessResource.VectorStore.of("session-s-1")
                .withScope(AccessResource.VectorStore.Scope.SESSION).withOwner(ANNA);

        assertThat(each(policy, OWNER, chatStore)).containsExactly(actions(true, true, true, true, true));
        assertThat(each(policy, ADMIN, chatStore)).containsExactly(actions(false, false, false, false, false));
        assertThat(each(policy, USER, chatStore.withOwner(null))).as("a chat's store without an owner")
                .containsExactly(actions(false, false, false, false, false));
    }

    @Test
    void a_users_own_agent_is_theirs_to_shape() {
        assertThat(each(policy, OWNER, AccessResource.Agent.of("mine").withOwner(ANNA)))
                .containsExactly(actions(true, true, true, true, true));
    }

    @Test
    void an_admin_shapes_their_own_namespace_and_no_other() {
        assertThat(policy.allows(ADMIN, MANAGE, AccessResource.Namespace.of("acme"))).isTrue();
        assertThat(policy.allows(ADMIN, MANAGE, AccessResource.Namespace.of("globex"))).isFalse();
        assertThat(policy.allows(USER, MANAGE, AccessResource.Namespace.of("acme"))).isFalse();
    }
}
