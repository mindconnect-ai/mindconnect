package ai.mindconnect.vectorstore.tools;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import javax.sql.DataSource;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Builds the {@link DefaultVectorStores} of a tool environment: where registry and built-in indexes live. */
final class VectorStoreSetup {

    private static final Logger log = LoggerFactory.getLogger(VectorStoreSetup.class);

    private VectorStoreSetup() {
    }

    /**
     * Empty when the environment lacks the embedding services or the mapper factory.
     *
     * <p>A runtime that keeps its data in Postgres registers its {@link Sql} and
     * {@link DataSource}: the registry then lives in that database, and so do the
     * built-in indexes — when it has pgvector, and unless {@code vectorStorePersistence}
     * says {@code file} or {@code vectorStoreUrl} names another database.
     */
    static Optional<VectorStores> fromEnvironment(ToolEnvironment env) {
        LlmEmbeddingGateway llmEmbeddingGateway = env.get(LlmEmbeddingGateway.class).orElse(null);
        LlmConfigRepository llmConfigRepository = env.get(LlmConfigRepository.class).orElse(null);
        JsonMapperFactory json = env.get(JsonMapperFactory.class).orElse(null);
        if (llmEmbeddingGateway == null || llmConfigRepository == null || json == null) {
            log.warn("Vector tools disabled: LlmEmbeddingGateway {}, LlmConfigRepository {}, JsonMapperFactory {}",
                    llmEmbeddingGateway == null ? "missing" : "ok", llmConfigRepository == null ? "missing" : "ok",
                    json == null ? "missing" : "ok");
            return Optional.empty();
        }
        Sql sql = env.get(Sql.class).orElse(null);
        DataSource runtimeDb = sql == null ? null : env.get(DataSource.class).orElse(null);
        Path baseDir = Path.of(env.getString("dataBaseDir").orElse("data"));
        VectorStoreTemplate defaultTemplate = new VectorStoreTemplate(DefaultVectorStores.DEFAULT_TEMPLATE,
                env.getString("vectorStoreEmbeddingConfig").orElse("embeddings"),
                "file-ingestion",
                Map.of("description", "Built-in template from mindconnect.vector-store.* properties"));

        String persistence = env.getString("vectorStorePersistence").orElse("");
        Optional<String> url = env.getString("vectorStoreUrl");
        Map<String, IndexDefinition> builtIn;
        String fileReason;
        if (IndexDefinition.FILE.equals(persistence)) {
            builtIn = builtIn(IndexDefinition.FILE, null, null, null);
            fileReason = "mindconnect.vector-store.persistence is '" + persistence + "'";
        } else if (url.isPresent()) {
            builtIn = builtIn(IndexDefinition.PGVECTOR, url.get(), env.getString("vectorStoreUser").orElse(null),
                    env.getString("vectorStorePassword").orElse(null));
            fileReason = null;
        } else if (runtimeDb != null) {
            builtIn = builtIn(IndexDefinition.PGVECTOR, null, null, null);
            fileReason = null;
        } else {
            builtIn = builtIn(IndexDefinition.FILE, null, null, null);
            fileReason = "file persistence";
        }
        Function<Namespace, VectorStoreRegistry> registries = sql == null
                ? fileRegistries(baseDir, json)
                : new PostgresVectorStores(sql, baseDir, json)::open;
        DefaultVectorStores.Host host = new DefaultVectorStores.Host(baseDir, sql, runtimeDb, builtIn, fileReason,
                env.get(EncryptionHelper.class).orElse(null), json);
        return Optional.of(new DefaultVectorStores(defaultTemplate, registries,
                new LegacyVectorStores(baseDir, runtimeDb, json), host, llmEmbeddingGateway, llmConfigRepository,
                // The host's scope, else the default namespace.
                env.get(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
    }

    /** The two built-in definitions of the given kind: the default table, and chat uploads apart from it. */
    static Map<String, IndexDefinition> builtIn(String kind, String url, String user, String password) {
        Map<String, IndexDefinition> builtIn = new LinkedHashMap<>();
        builtIn.put(IndexDefinition.DEFAULT, new IndexDefinition(IndexDefinition.DEFAULT, kind, null, url, user,
                password, null, "Built-in: everything that names no index of its own"));
        builtIn.put(IndexDefinition.CHAT_UPLOADS, new IndexDefinition(IndexDefinition.CHAT_UPLOADS, kind,
                DefaultVectorStores.CHAT_TABLE, url, user, password, null, "Built-in: the files attached to chats, apart from the rest"));
        return Map.copyOf(builtIn);
    }

    static Function<Namespace, VectorStoreRegistry> fileRegistries(Path baseDir, JsonMapperFactory json) {
        return ns -> new FileVectorStoreRegistry(baseDir.resolve(ns.value()).resolve("vector-stores"), json);
    }
}
