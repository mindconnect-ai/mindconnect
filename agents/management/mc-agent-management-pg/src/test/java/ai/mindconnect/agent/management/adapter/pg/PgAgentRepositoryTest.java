package ai.mindconnect.agent.management.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.agent.management.RepositoryAgentManagement;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;

/**
 * Against a real Postgres, or skipped:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 */
class PgAgentRepositoryTest {

    private Sql sql;

    @BeforeEach
    void an_empty_table() {
        PGSimpleDataSource database = new PGSimpleDataSource();
        database.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        database.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        database.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection connection = database.getConnection()) {
            assumeTrue(connection.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        sql = Sql.of(database);
        sql.execute("DROP TABLE IF EXISTS mc_managed_agent");
    }

    private AgentManagement in(String namespace) {
        return new RepositoryAgentManagement(
                new PgAgentRepository(sql, ScopeSupplier.fixed(new Namespace(namespace))).initSchema());
    }

    private static AgentDefinition definition(String name) {
        return AgentDefinition.builder()
                .name(name)
                .description("Looks things up.")
                .instructions("You research.")
                .model("small")
                .toolBindings(List.of(new ToolBinding("web_search", false, Map.of("needsApproval", true))))
                .maxRounds(6)
                .metadata("subAgents", List.of("fact-checker"))
                .build();
    }

    @Test
    void an_agent_comes_back_as_it_was_stored_and_is_changed_under_its_version() {
        AgentManagement agents = in("a");
        ManagedAgent created = agents.create(
                ManagedAgent.of(definition("researcher")).shownAs(Optional.of("assistants"), Optional.of("telescope"),
                        Optional.of("What shall I look up?")));

        // The management stamps the agent's id into its definition, for the tools that keep something per agent.
        assertThat(agents.findAgent(created.id()).orElseThrow().definition())
                .isEqualTo(definition("researcher").toBuilder().metadata(AgentDefinition.AGENT_ID, created.id().value()).build());
        assertThat(agents.findAgent(created.id()).orElseThrow().group()).contains("assistants");

        ManagedAgent renamed = agents.update(created.id(), 1, agent -> agent.withDefinition(definition("scout")));

        assertThat(renamed.version()).isEqualTo(2);
        assertThat(agents.findByName("scout")).isPresent();
        assertThatThrownBy(() -> agents.update(created.id(), 1, agent -> agent))
                .isInstanceOf(StaleVersionException.class);
    }

    @Test
    void agents_are_listed_by_name_within_their_namespace_and_deleted() {
        AgentManagement a = in("a");
        ManagedAgent writer = a.create(ManagedAgent.of(definition("writer")));
        a.create(ManagedAgent.of(definition("researcher")));
        in("b").create(ManagedAgent.of(definition("elsewhere")));

        assertThat(a.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("researcher", "writer");

        a.delete(writer.id());

        assertThat(a.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("researcher");
        assertThat(in("b").getAgents()).hasSize(1);
    }

    @Test
    void sub_agents_and_skills_set_through_the_definition_stand_in_the_document_where_stored_agents_have_them() {
        ManagedAgent created = in("a").create(ManagedAgent.of(AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .subAgents(List.of("researcher"))
                .skills(List.of())
                .build()));

        assertThat(sql.scalar("SELECT doc->'definition'->'metadata'->>'subAgents' FROM mc_managed_agent WHERE id = ?",
                String.class, created.id().value())).isEqualTo("[\"researcher\"]");
        assertThat(sql.scalar("SELECT doc->'definition'->'metadata'->>'skills' FROM mc_managed_agent WHERE id = ?",
                String.class, created.id().value())).isEqualTo("[]");
        assertThat(sql.scalar("SELECT count(*) FROM jsonb_object_keys((SELECT doc->'definition' FROM mc_managed_agent"
                + " WHERE id = ?))", Long.class, created.id().value()))
                .as("name, description, instructions, model settings, tools, rounds, metadata").isEqualTo(7L);
    }

    @Test
    void a_row_that_is_no_agent_any_more_is_left_out_and_the_others_are_listed() {
        AgentManagement agents = in("a");
        agents.create(ManagedAgent.of(definition("researcher")));
        ManagedAgent broken = agents.create(ManagedAgent.of(definition("writer")));
        // An agent stored before every agent had to name its model.
        sql.update("UPDATE mc_managed_agent SET doc = jsonb_set(doc, '{definition,modelSettings,model}', 'null') "
                + "WHERE id = ?", broken.id().value());

        assertThat(agents.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("researcher");
    }
}
