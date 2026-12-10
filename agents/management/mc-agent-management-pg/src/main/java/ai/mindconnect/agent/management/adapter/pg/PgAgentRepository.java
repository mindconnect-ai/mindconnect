package ai.mindconnect.agent.management.adapter.pg;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.access.sql.AccessFilterSql;
import ai.mindconnect.jdbc.SqlCondition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.JdbcException;
import ai.mindconnect.jdbc.RowMapper;
import ai.mindconnect.jdbc.Sql;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link AgentRepository} on Postgres: one row of {@code mc_managed_agent}
 * per agent, keyed by {@code (namespace, id)}, the agent as the document
 * and its name beside it for whoever looks at the table. Every statement
 * matches the namespace of the current call.
 */
public final class PgAgentRepository implements AgentRepository {

    private static final Logger log = LoggerFactory.getLogger(PgAgentRepository.class);

    private final Sql sql;
    private final DocumentTable<ManagedAgent> agents;
    private final ScopeSupplier scope;
    private final AccessFilterSupplier access;

    public PgAgentRepository(Sql sql, ScopeSupplier scope, AccessFilterSupplier access) {
        this.sql = sql;
        this.scope = scope;
        this.access = access;
        this.agents = DocumentTable.of(ManagedAgent.class)
                .table("mc_managed_agent")
                .partitionKey("namespace", "TEXT", agent -> scope.namespace().value())
                .id("id", "TEXT", agent -> agent.id().value())
                .column("name", "TEXT", agent -> agent.definition().name())
                .index("namespace", "name")
                .build(sql);
    }

    /** Creates the table and its index where they are missing. */
    public PgAgentRepository initSchema() {
        agents.createSchema();
        return this;
    }

    @Override
    public ManagedAgent insert(ManagedAgent agent) {
        if (!agents.insert(agent)) {
            throw new IllegalStateException("Agent " + agent.id().value() + " exists already");
        }
        return agent;
    }

    @Override
    public Optional<ManagedAgent> findById(AgentId id) {
        return agents.findById(scope.namespace().value(), id.value());
    }

    @Override
    public Optional<ManagedAgent> findByName(String name) {
        return agents.findOne("WHERE namespace = ? AND name = ? ORDER BY id LIMIT 1", scope.namespace().value(), name);
    }

    /**
     * Every agent of the namespace the current scope may read, asked for in the query; a row that is no agent
     * any more is logged and left out, the rest still listed.
     */
    @Override
    public List<ManagedAgent> findAll() {
        RowMapper<ManagedAgent> agent = agents.mapper();
        // An agent names no owner: only a filter of every one or of names lets one through.
        SqlCondition readable = AccessFilterSql.of(access.filterFor(AccessAction.READ, AccessResource.Agent.class),
                "NULL", "name");
        return sql.query("SELECT id, namespace, doc FROM mc_managed_agent WHERE namespace = ? AND "
                        + readable.sql() + " ORDER BY name, id",
                row -> {
                    try {
                        return agent.map(row);
                    } catch (JdbcException e) {
                        log.warn("Agent {} cannot be read and is left out: {}", row.string("id"), e.getMessage());
                        return null;
                    }
                }, readable.parametersAfter(scope.namespace().value()))
                .stream().filter(Objects::nonNull).toList();
    }

    /** Reads the row {@code FOR UPDATE} and writes the change in the same transaction. */
    @Override
    public Optional<ManagedAgent> update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return agents.update(scope.namespace().value(), id.value(), change);
    }

    @Override
    public boolean deleteById(AgentId id) {
        return agents.deleteById(scope.namespace().value(), id.value());
    }
}
