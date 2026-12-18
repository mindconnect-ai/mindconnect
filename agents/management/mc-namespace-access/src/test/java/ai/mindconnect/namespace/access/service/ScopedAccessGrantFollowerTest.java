package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.out.AccessAuditListener;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;

/**
 * A definition renamed or deleted takes the grants on its name along; those on a pattern stay. The follower
 * decides nothing: its callers have asked the guard before they wrote.
 */
class ScopedAccessGrantFollowerTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId DAVE = UserId.of("dave");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private final List<AccessChange> changes = new ArrayList<>();
    private final AccessAuditListener audit = new AccessAuditListener() {
        @Override
        public void onDecided(ai.mindconnect.agent.access.domain.AccessDecision decision) {
        }

        @Override
        public void onChanged(AccessChange change) {
            changes.add(change);
        }
    };
    private ScopedAccessGrantFollower follower = followerFor(CAROL);

    private ScopedAccessGrantFollower followerFor(UserId user) {
        return new ScopedAccessGrantFollower(() -> Scope.of(ACME, user),
                new GroupPrincipalResolver(List.of(new NamespaceGroupProvider(() -> Optional.of(namespaces), false))),
                new RuleAccessPolicy(DefaultAccessRules.of(false), List.of(audit)), () -> Optional.of(namespaces));
    }

    @BeforeEach
    void acme() {
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "help*", Set.of("group:staff")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.SKILL, "helpdesk", Set.of("group:support"))));
    }

    private List<AccessGrant> grants() {
        return namespaces.findNamespace(ACME).orElseThrow().grants();
    }

    @Test
    void a_rename_moves_the_grants_on_the_name_and_leaves_patterns_and_other_kinds() {
        follower.onRenamed(AccessResource.Agent.of("helpdesk"), AccessResource.Agent.of("support-desk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name())
                .containsExactlyInAnyOrder("AGENT support-desk", "AGENT help*", "SKILL helpdesk");
        assertThat(changes).singleElement().satisfies(change ->
                assertThat(change.what()).isEqualTo(AccessResource.Agent.of("support-desk")));
    }

    @Test
    void a_delete_removes_the_grants_on_the_name_only() {
        follower.onDeleted(AccessResource.Skill.of("helpdesk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name())
                .containsExactlyInAnyOrder("AGENT helpdesk", "AGENT help*");
        assertThat(changes).hasSize(1);
    }

    @Test
    void an_llm_configs_grants_follow_its_rename_and_a_workflows_go_with_its_delete() {
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "helpdesk", Set.of("group:support"))));

        follower.onRenamed(AccessResource.LlmConfig.of("opus"), AccessResource.LlmConfig.of("opus-5"));
        follower.onDeleted(AccessResource.Workflow.of("helpdesk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name()).containsExactlyInAnyOrder(
                "AGENT helpdesk", "AGENT help*", "SKILL helpdesk", "LLM_CONFIG opus-5");
        assertThat(changes).hasSize(2);
    }

    @Test
    void what_changes_no_grant_is_not_saved_nor_told() {
        follower.onRenamed(AccessResource.Agent.of("writer"), AccessResource.Agent.of("author"));
        follower.onRenamed(AccessResource.Agent.of("helpdesk"), AccessResource.Agent.of("helpdesk"));
        follower.onDeleted(AccessResource.Tool.of("web_search"));

        assertThat(grants()).hasSize(3);
        assertThat(changes).isEmpty();
    }

    @Test
    void deleting_a_chat_store_removes_the_grants_on_its_name_for_its_owner_as_told() {
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.VECTOR_STORE, "session-daves-chat", Set.of("group:support"))));
        follower = followerFor(DAVE);

        // Decides nothing: the caller asked the guard about this store, its owner's, before it deleted it.
        follower.onDeleted(new AccessResource.VectorStore("session-daves-chat", AccessResource.VectorStore.Scope.SESSION,
                DAVE));

        assertThat(grants()).hasSize(3);
        assertThat(changes).singleElement().satisfies(change -> assertThat(change.who().userIfAny()).contains(DAVE));
    }

    @Test
    void a_definition_written_is_reported_to_the_audit_as_whoever_the_work_runs_for() {
        follower.onChanged(AccessResource.Skill.of("release"), "created");

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.who().user()).isEqualTo(CAROL);
            assertThat(change.what()).isEqualTo(AccessResource.Skill.of("release"));
            assertThat(change.change()).isEqualTo("created");
        });
    }
}
