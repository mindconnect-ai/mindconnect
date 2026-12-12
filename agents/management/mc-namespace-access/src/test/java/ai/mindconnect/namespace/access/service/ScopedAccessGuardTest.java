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

/** A definition renamed or deleted takes the grants on its name along; those on a pattern stay. */
class ScopedAccessGuardTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private final List<AccessChange> changes = new ArrayList<>();
    private final AccessAuditListener audit = new AccessAuditListener() {
        @Override
        public void decided(ai.mindconnect.agent.access.domain.AccessDecision decision) {
        }

        @Override
        public void changed(AccessChange change) {
            changes.add(change);
        }
    };
    private final ScopedAccessGuard guard = new ScopedAccessGuard(() -> Scope.of(ACME, CAROL),
            new GroupPrincipalResolver(List.of(new NamespaceGroupProvider(() -> Optional.of(namespaces), false))),
            new RuleAccessPolicy(List.of(), List.of(audit)), () -> Optional.of(namespaces));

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
        guard.renamed(AccessResource.Agent.of("helpdesk"), AccessResource.Agent.of("support-desk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name())
                .containsExactlyInAnyOrder("AGENT support-desk", "AGENT help*", "SKILL helpdesk");
        assertThat(changes).singleElement().satisfies(change ->
                assertThat(change.what()).isEqualTo(AccessResource.Agent.of("support-desk")));
    }

    @Test
    void a_delete_removes_the_grants_on_the_name_only() {
        guard.deleted(AccessResource.Skill.of("helpdesk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name())
                .containsExactlyInAnyOrder("AGENT helpdesk", "AGENT help*");
        assertThat(changes).hasSize(1);
    }

    @Test
    void an_llm_configs_grants_follow_its_rename_and_a_workflows_go_with_its_delete() {
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "helpdesk", Set.of("group:support"))));

        guard.renamed(AccessResource.LlmConfig.of("opus"), AccessResource.LlmConfig.of("opus-5"));
        guard.deleted(AccessResource.Workflow.of("helpdesk"));

        assertThat(grants()).extracting(grant -> grant.kind() + " " + grant.name()).containsExactlyInAnyOrder(
                "AGENT helpdesk", "AGENT help*", "SKILL helpdesk", "LLM_CONFIG opus-5");
        assertThat(changes).hasSize(2);
    }

    @Test
    void what_changes_no_grant_is_not_saved_nor_told() {
        guard.renamed(AccessResource.Agent.of("writer"), AccessResource.Agent.of("author"));
        guard.renamed(AccessResource.Agent.of("helpdesk"), AccessResource.Agent.of("helpdesk"));
        guard.deleted(AccessResource.Tool.of("web_search"));

        assertThat(grants()).hasSize(3);
        assertThat(changes).isEmpty();
    }

    @Test
    void a_definition_written_is_reported_to_the_audit_as_whoever_the_work_runs_for() {
        guard.changed(AccessResource.Skill.of("release"), "created");

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.who().user()).isEqualTo(CAROL);
            assertThat(change.what()).isEqualTo(AccessResource.Skill.of("release"));
            assertThat(change.change()).isEqualTo("created");
        });
    }
}
