package ai.mindconnect.namespace.adapter.pg;

import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PgNamespaceRepositoryTest {

    private PgNamespaceRepository repo;
    private Sql sql;

    @BeforeEach
    void setUp() {
        // The runtime's mapper writes an id as its plain value, as the stored rows hold it.
        sql = Sql.of(TestDb.require(), Json.of(new JsonMapperFactory(List.of(new IdJsonModule()))));
        sql.execute("DROP TABLE IF EXISTS mc_namespace");
        repo = new PgNamespaceRepository(sql).initSchema();
    }

    private static final Email DAVID = Email.of("david@local");
    private static final Email ALICE = Email.of("alice@local");

    private static NamespaceDefinition acme(Email... users) {
        return new NamespaceDefinition(new Namespace("acme"), "ACME", DAVID,
                Instant.parse("2026-09-15T12:00:00Z"), Set.of(), Set.of(users), null, null, null, null);
    }

    private static Actor who(String name) {
        return Actor.of(UserId.of(name), Email.of(name + "@local"));
    }

    @Test
    void aNamespaceSurvivesTheRoundTripAndASaveReplacesIt() {
        repo.save(acme());
        repo.save(acme(ALICE));

        assertThat(repo.findById(new Namespace("acme"))).contains(acme(ALICE));
        assertThat(repo.findAll()).hasSize(1);
    }

    @Test
    void theNamespacesVariablesSurviveTheRoundTrip() {
        NamespaceDefinition acme = acme(ALICE).withEnvironment(java.util.Map.of("OPENAI_API_KEY", "enc:abc"));
        assertThat(repo.insert(acme)).isTrue();

        assertThat(repo.findById(new Namespace("acme"))).contains(acme);
        assertThat(repo.findFor(who("alice"))).singleElement().extracting(NamespaceDefinition::environment)
                .isEqualTo(java.util.Map.of("OPENAI_API_KEY", "enc:abc"));
    }

    @Test
    void findForAnswersTheNMSide() {
        repo.save(acme(ALICE));
        repo.save(new NamespaceDefinition(new Namespace("beta"), null, ALICE,
                Instant.parse("2026-09-15T12:00:00Z"), Set.of(), Set.of(), null, null, null, null));

        assertThat(repo.findFor(who("alice"))).extracting(NamespaceDefinition::id)
                .containsExactly(new Namespace("acme"), new Namespace("beta"));
        assertThat(repo.findFor(who("david"))).extracting(NamespaceDefinition::id)
                .containsExactly(new Namespace("acme"));
    }

    @Test
    void deleteRemovesTheRow() {
        repo.save(acme());

        assertThat(repo.deleteById(new Namespace("acme"))).isTrue();
        assertThat(repo.deleteById(new Namespace("acme"))).isFalse();
        assertThat(repo.findAll()).isEmpty();
    }

    @Test
    void theGroupsAndGrantsSurviveTheRoundTrip() {
        NamespaceDefinition acme = acme(ALICE).withGroup("support", Set.of(ALICE))
                .withGrant(AccessGrant.of(AccessGrant.Kind.TOOL, "bank_*", Set.of("user:alice@local")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("user:alice@local")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "payroll", Set.of("user:alice@local")));
        repo.save(acme);

        assertThat(repo.findById(new Namespace("acme"))).contains(acme);
    }

    @Test
    void aRowWrittenBeforeGroupsAndGrantsReadsWithNone() {
        repo.save(acme(ALICE));
        // The row as it was stored before there were groups and grants: without the two keys.
        Sql.of(TestDb.require()).execute("UPDATE mc_namespace SET doc = doc - 'groups' - 'grants'");

        assertThat(repo.findById(new Namespace("acme"))).get()
                .satisfies(ns -> assertThat(ns.groups()).isEmpty())
                .satisfies(ns -> assertThat(ns.grants()).isEmpty())
                .satisfies(ns -> assertThat(ns.users()).containsExactly(ALICE));
    }

    @Test
    void a_grant_of_a_kind_this_version_does_not_know_is_ignored_and_kept_through_a_save() throws Exception {
        String newer = "{\"kind\": \"SOMETHING_NEW\", \"name\": \"gpt-*\", \"action\": \"USE\", \"grantees\": [\"group:support\"]}";
        repo.save(acme(ALICE).withGroup("support", Set.of(ALICE))
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support"))));
        sql.update("UPDATE mc_namespace SET doc = jsonb_set(doc, '{grants}', (doc->'grants') || ?) WHERE id = 'acme'",
                Jsonb.of("[" + newer + "]"));

        NamespaceDefinition read = repo.findById(new Namespace("acme")).orElseThrow();
        assertThat(read.grants()).extracting(AccessGrant::name).containsExactly("helpdesk");
        assertThat(repo.findAll()).singleElement().extracting(NamespaceDefinition::grants).isEqualTo(read.grants());

        repo.save(read.withoutGrants(AccessGrant.Kind.AGENT, "helpdesk").withUser(Email.of("bob@local")));

        assertThat(sql.scalar("SELECT (doc->'grants')::text FROM mc_namespace WHERE id = 'acme'", String.class))
                .isEqualTo("[" + newer + "]");
        assertThat(repo.findById(new Namespace("acme")).orElseThrow().grants()).isEmpty();
    }
}
