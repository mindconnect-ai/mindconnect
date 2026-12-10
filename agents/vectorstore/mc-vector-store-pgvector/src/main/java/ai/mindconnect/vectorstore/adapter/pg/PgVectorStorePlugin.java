package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.plugin.EmbeddingIndexProvider;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.service.LegacyStoreSource;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;

import javax.sql.DataSource;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The vector stores in Postgres. Under Postgres persistence the records are kept in the data source the
 * {@link PersistenceSetting} of {@value VectorStorePlugin#STORE} names, and the {@code vs_} tables of before
 * 0.9 are imported. Under any persistence the pgvector indexes are there: in the application's database, in
 * the one {@code vector-store.url} names, or in a database of a definition's own.
 */
public final class PgVectorStorePlugin implements Plugin {

    @Override
    public String name() {
        return "vector-stores-pg";
    }

    @Override
    public Set<Class<? extends Plugin>> dependsOn() {
        return Set.of(VectorStorePlugin.class);
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting setting = VectorStorePlugin.setting(registry);
        boolean postgres = setting.kind() == Persistence.POSTGRES;
        Supplier<DataSource> database = () -> registry.get(DataSourceService.class).get(setting.datasource());
        if (postgres) {
            registry.provide(VectorStorePersistence.class, () -> new PgVectorStorePersistence(
                    Sql.of(database.get(), records(registry.get(JsonMapperFactory.class))),
                    registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local)).initSchema());
            registry.contribute(LegacyStoreSource.class, new VsTableLegacyStoreSource(database));
        }
        String url = registry.setting(VectorStorePlugin.URL);
        Optional<IndexDefinition> vectorStoreDatabase = url.isBlank() ? Optional.empty()
                : Optional.of(IndexDefinition.pgvector(IndexDefinition.DEFAULT).withDatabase(url,
                        registry.setting(VectorStorePlugin.USER), registry.setting(VectorStorePlugin.PASSWORD)));
        IndexDatabases databases = new IndexDatabases(
                () -> postgres ? Optional.of(database.get()) : Optional.empty(), vectorStoreDatabase,
                () -> registry.find(SecretCipher.class),
                // The runtime's chain; a library without one reads the process environment it runs in.
                () -> registry.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system));
        registry.contribute(EmbeddingIndexProvider.class, new PgEmbeddingIndexProvider(databases,
                registry.supplier(JsonMapperFactory.class),
                setting.kind().name().toLowerCase(Locale.ROOT) + " persistence"));
    }

    /**
     * The stored-document recipe; {@code isPgvector()} of an index definition is a question, not a property,
     * so the rows keep the keys they always had.
     */
    private static Json records(JsonMapperFactory jsonMapperFactory) {
        Json json = Json.of(jsonMapperFactory);
        json.mapper().setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE);
        return json;
    }
}
