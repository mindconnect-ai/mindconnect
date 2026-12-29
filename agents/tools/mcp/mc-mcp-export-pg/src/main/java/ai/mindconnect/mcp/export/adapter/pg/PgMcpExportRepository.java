package ai.mindconnect.mcp.export.adapter.pg;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.mcp.export.service.McpExportJsonConverter;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/**
 * Exports on Postgres: one row of {@code mc_mcp_export} each, keyed by {@code (namespace, name)},
 * holding the document a file of the file store holds. Every statement matches the namespace the
 * scope names for the current call. A row that is no export is skipped with a warning: one bad
 * export must not cost the others.
 */
public final class PgMcpExportRepository implements McpExportRepository {

    private static final Logger log = LoggerFactory.getLogger(PgMcpExportRepository.class);

    private final ScopeSupplier scope;
    private final McpExportJsonConverter converter;
    private final DocumentTable<ObjectNode> exports;

    public PgMcpExportRepository(Sql sql, ScopeSupplier scope, ObjectMapper mapper) {
        this.scope = scope;
        this.converter = new McpExportJsonConverter(mapper);
        this.exports = DocumentTable.of(ObjectNode.class)
                .table("mc_mcp_export")
                .partitionKey("namespace", "TEXT", document -> scope.namespace().value())
                .id("name", "TEXT", document -> document.get("name").asText())
                .build(sql);
    }

    public PgMcpExportRepository initSchema() {
        exports.createSchema();
        return this;
    }

    @Override
    public Optional<McpExportDefinition> findByName(String name) {
        return exports.findById(scope.namespace().value(), name).flatMap(this::read);
    }

    @Override
    public List<McpExportDefinition> findAll() {
        return exports.find("WHERE namespace = ? ORDER BY name", scope.namespace().value()).stream()
                .flatMap(document -> read(document).stream()).toList();
    }

    private Optional<McpExportDefinition> read(ObjectNode document) {
        try {
            return Optional.of(converter.toExport(document));
        } catch (IllegalArgumentException e) {
            log.warn("MCP export '{}' of namespace '{}' is not readable and is left out: {}",
                    document.path("name").asText(), scope.namespace().value(), e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void save(McpExportDefinition export) {
        exports.save(converter.toDocument(export));
    }

    @Override
    public void deleteByName(String name) {
        exports.deleteById(scope.namespace().value(), name);
    }
}
