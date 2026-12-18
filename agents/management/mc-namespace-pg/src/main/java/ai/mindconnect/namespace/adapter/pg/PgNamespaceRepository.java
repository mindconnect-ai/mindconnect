package ai.mindconnect.namespace.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.service.NamespaceJson;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Optional;

/**
 * {@link NamespaceRepository} on Postgres: one row of {@code mc_namespace} per
 * namespace, keyed by the id alone — the table is installation-wide, there is
 * no partition column here. Kept as JSON documents, so that a grant this
 * version does not know is written back as it was ({@link NamespaceJson}).
 */
public class PgNamespaceRepository implements NamespaceRepository {

    private final DocumentTable<ObjectNode> namespaces;
    private final NamespaceJson json;

    /** Share a {@link Sql} — and with it the application's JSON mapper — with the other stores. */
    public PgNamespaceRepository(Sql sql) {
        this.json = new NamespaceJson(sql.json().mapper());
        this.namespaces = DocumentTable.of(ObjectNode.class)
                .table("mc_namespace")
                .id("id", "TEXT", document -> document.path("id").asText())
                .build(sql);
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}). */
    public PgNamespaceRepository initSchema() {
        namespaces.createSchema();
        return this;
    }

    @Override
    public Optional<NamespaceDefinition> findById(Namespace id) {
        return namespaces.findById(id.value()).map(json::read);
    }

    @Override
    public List<NamespaceDefinition> findAll() {
        return namespaces.find("ORDER BY id").stream().map(json::read).toList();
    }

    @Override
    public void save(NamespaceDefinition namespace) {
        namespaces.compute(namespace.id().value(), stored -> json.write(namespace, stored));
    }

    @Override
    public boolean insert(NamespaceDefinition namespace) {
        return namespaces.insert(json.write(namespace, Optional.empty()));
    }

    @Override
    public boolean deleteById(Namespace id) {
        return namespaces.deleteById(id.value());
    }
}
