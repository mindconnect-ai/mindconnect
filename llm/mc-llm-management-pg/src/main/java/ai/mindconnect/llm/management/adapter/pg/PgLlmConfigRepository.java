package ai.mindconnect.llm.management.adapter.pg;

import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import ai.mindconnect.common.Versions;

/**
 * {@link LlmConfigRepository} on Postgres. Each config is one row of
 * {@code mc_llm_config}, keyed by {@code (namespace, id)}: the JSON document,
 * and the name beside it because that is what the gateway looks configs up by.
 * Every statement matches the namespace the scope names for the current call.
 *
 * <p>Two configs with the same name are not refused; {@link #findByName} returns the first of
 * {@link #findAll}, by id, so that saving one of them does not change which one an agent gets.
 *
 * <p>The API key is stored as it arrives; encryption is {@code EncryptingLlmConfigRepository}'s job.
 */
public final class PgLlmConfigRepository implements LlmConfigRepository {

    private final DocumentTable<LlmConfig> configs;
    private final TenantScope scope;

    /** Takes the application's {@link Sql} and with it its JSON mapper, which needs mc-llm-jackson's module. */
    public PgLlmConfigRepository(Sql sql, TenantScope scope) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.configs = DocumentTable.of(LlmConfig.class)
                .table("mc_llm_config")
                .partitionKey("namespace", "TEXT", c -> scope.tenant().namespace())
                .id("id", "TEXT", c -> c.id().value())
                .requiredColumn("name", "TEXT", LlmConfig::name)
                .index("namespace", "name")
                .build(sql);
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}). */
    public PgLlmConfigRepository initSchema() {
        configs.createSchema();
        return this;
    }

    /** Checks the version against the row read {@code FOR UPDATE} and stores it one higher, in one transaction. */
    @Override
    public void save(LlmConfig config) {
        configs.compute(scope.tenant().namespace(), config.id().value(), current ->
                config.withVersion(Versions.next(
                        current.map(LlmConfig::version).orElse(null), config.version(),
                        "LlmConfig", config.id().value())));
    }

    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        return configs.findById(scope.tenant().namespace(), id.value());
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return configs.findOne("WHERE namespace = ? AND name = ? ORDER BY id LIMIT 1", scope.tenant().namespace(), name);
    }

    @Override
    public List<LlmConfig> findAll() {
        return configs.find("WHERE namespace = ? ORDER BY name, id", scope.tenant().namespace());
    }

    @Override
    public void deleteById(LlmConfigId id) {
        configs.deleteById(scope.tenant().namespace(), id.value());
    }
}
