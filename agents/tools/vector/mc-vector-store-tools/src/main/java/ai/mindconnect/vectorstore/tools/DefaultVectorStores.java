package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.vectorstore.embedding.EmbeddingIndex;
import ai.mindconnect.vectorstore.embedding.FileEntryStore;
import ai.mindconnect.vectorstore.pgvector.PgEmbeddingIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The one {@link VectorStores} implementation: templates from the host's
 * {@code mindconnect.vector-store.*} properties plus the persisted ones, and
 * per namespace one {@link VectorStoreRegistry} and one {@link EmbeddingIndex}
 * per {@link IndexDefinition index}. Every call works in the namespace the
 * scope names for it; a namespace's registry and indexes are opened on its
 * first call and kept, because a namespace may define its indexes its own way.
 *
 * <p>The registry follows the runtime's persistence ({@link PostgresVectorStores}
 * or files); the indexes follow their definitions. A pgvector definition whose
 * database has no pgvector falls back to files, and says so. Old per-store
 * storage is imported once per namespace ({@link LegacyVectorStores}).
 */
public final class DefaultVectorStores implements VectorStores {

    private static final Logger log = LoggerFactory.getLogger(DefaultVectorStores.class);

    public static final String DEFAULT_TEMPLATE = "default";

    /** The built-in chat-uploads index's table, apart from everything else. */
    public static final String CHAT_TABLE = "mc_embedding_chat";

    private static final String FILE = IndexDefinition.FILE;

    private final VectorStoreTemplate defaultTemplate;
    private final Map<Namespace, VectorStoreRegistry> registries = new ConcurrentHashMap<>();
    private final Function<Namespace, VectorStoreRegistry> openRegistry;
    /** The indexes opened per namespace, by name, with the definition they were opened from. */
    private final Map<Namespace, Map<String, Opened>> opened = new ConcurrentHashMap<>();
    /** The namespaces whose old stores have been looked at in this process. */
    private final Set<Namespace> imported = ConcurrentHashMap.newKeySet();
    /** Null when there is nothing to look for. */
    private final LegacyVectorStores legacy;
    private final Host host;
    private final IndexDatabases databases;
    private final EmbeddingModels embeddingModels;
    /** Who says which namespace a call works in. */
    private final ScopeSupplier scope;

    /**
     * What the host brings: its data directory, the application's database (null
     * on files), the built-in index definitions, why they are on files when they
     * are, how passwords of definitions are decrypted, and the mapper factory
     * every store and index on files writes with.
     */
    record Host(Path baseDir, Sql runtimeSql, DataSource runtimeDb, Map<String, IndexDefinition> builtIn,
                String fileReason, EncryptionHelper encryption, JsonMapperFactory json) {}

    private record Opened(IndexDefinition definition, EmbeddingIndex index, String location) {}

    /** Registry and indexes on files, under {@code <baseDir>/<namespace>/}. */
    @TestOnly
    DefaultVectorStores(VectorStoreTemplate defaultTemplate, Path baseDir, LlmEmbeddingGateway llmEmbeddingGateway,
                        LlmConfigRepository llmConfigRepository, ScopeSupplier scope, JsonMapperFactory json) {
        this(defaultTemplate, fileRegistries(baseDir, json), new LegacyVectorStores(baseDir, null, json),
                new Host(baseDir, null, null, builtIn(FILE, null, null, null), "file persistence", null,
                        json),
                new EmbeddingModels(llmEmbeddingGateway, llmConfigRepository, EnvVarResolver.system()),
                EnvVarResolver.system(), scope);
    }

    /**
     * @param environment where a {@code ${VAR}} in an index definition's password is looked up: a
     *                    namespace writes the definition and the URL it is sent to, so on a server
     *                    the variables the operator allows, never the whole process environment
     */
    DefaultVectorStores(VectorStoreTemplate defaultTemplate, Function<Namespace, VectorStoreRegistry> openRegistry,
                        LegacyVectorStores legacy, Host host, EmbeddingModels embeddingModels,
                        EnvVarResolver environment, ScopeSupplier scope) {
        this.defaultTemplate = defaultTemplate;
        this.openRegistry = openRegistry;
        this.legacy = legacy;
        this.host = host;
        this.databases = new IndexDatabases(host.runtimeDb(), host.builtIn().get(IndexDefinition.DEFAULT),
                host.encryption(), environment);
        this.embeddingModels = embeddingModels;
        this.scope = java.util.Objects.requireNonNull(scope, "scope");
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
        Optional<String> lacking = lacking(env);
        if (lacking.isPresent()) {
            // Not a warning: an environment without the embedding services — the builder's built-in tools
            // have none — simply has no vector stores. Who needs them says so: a tool an agent names, once
            // (SpiToolRegistry), a service that cannot be made, by failing.
            log.debug("No vector stores: {}", lacking.get());
            return Optional.empty();
        }
        LlmEmbeddingGateway llmEmbeddingGateway = env.get(LlmEmbeddingGateway.class).orElseThrow();
        LlmConfigRepository llmConfigRepository = env.get(LlmConfigRepository.class).orElseThrow();
        JsonMapperFactory json = env.get(JsonMapperFactory.class).orElseThrow();
        Sql sql = env.get(Sql.class).orElse(null);
        DataSource runtimeDb = sql == null ? null : env.get(DataSource.class).orElse(null);
        Path baseDir = Path.of(env.getString("dataBaseDir").orElse("data"));
        VectorStoreTemplate defaultTemplate = new VectorStoreTemplate(DEFAULT_TEMPLATE,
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
        Host host = new Host(baseDir, sql, runtimeDb, builtIn, fileReason,
                env.get(EncryptionHelper.class).orElse(null), json);
        // The runtime's chain; a library without one reads the process environment it runs in.
        EnvVarResolver environment = env.get(EnvVarResolver.class).orElseGet(EnvVarResolver::system);
        return Optional.of(new DefaultVectorStores(defaultTemplate, registries,
                new LegacyVectorStores(baseDir, runtimeDb, json), host,
                new EmbeddingModels(llmEmbeddingGateway, llmConfigRepository, environment), environment,
                // The host's scope, else the default namespace.
                env.get(ScopeSupplier.class).orElseGet(ScopeSupplier::local)));
    }

    /**
     * What the environment lacks for vector stores — the embedding services or the mapper factory —
     * in words for whoever names a knowledge tool; empty when it has everything.
     */
    static Optional<String> lacking(ToolEnvironment env) {
        List<String> missing = new ArrayList<>();
        if (env.get(LlmEmbeddingGateway.class).isEmpty()) missing.add(LlmEmbeddingGateway.class.getSimpleName());
        if (env.get(LlmConfigRepository.class).isEmpty()) missing.add(LlmConfigRepository.class.getSimpleName());
        if (env.get(JsonMapperFactory.class).isEmpty()) missing.add(JsonMapperFactory.class.getSimpleName());
        return missing.isEmpty() ? Optional.empty()
                : Optional.of("the runtime provides no " + String.join(", ", missing)
                        + " — the vector stores need an embedding model");
    }

    /** The two built-in definitions of the given kind: the default table, and chat uploads apart from it. */
    private static Map<String, IndexDefinition> builtIn(String kind, String url, String user, String password) {
        Map<String, IndexDefinition> builtIn = new LinkedHashMap<>();
        builtIn.put(IndexDefinition.DEFAULT, new IndexDefinition(IndexDefinition.DEFAULT, kind, null, url, user,
                password, null, "Built-in: everything that names no index of its own"));
        builtIn.put(IndexDefinition.CHAT_UPLOADS, new IndexDefinition(IndexDefinition.CHAT_UPLOADS, kind,
                CHAT_TABLE, url, user, password, null, "Built-in: the files attached to chats, apart from the rest"));
        return Map.copyOf(builtIn);
    }

    private static Function<Namespace, VectorStoreRegistry> fileRegistries(Path baseDir, JsonMapperFactory json) {
        return ns -> new FileVectorStoreRegistry(baseDir.resolve(ns.value()).resolve("vector-stores"), json);
    }
    /** Forgets {@code namespace}'s registry and indexes; its files and rows are gone with the namespace. */
    public void forget(Namespace namespace) {
        registries.remove(namespace);
        imported.remove(namespace);
        Map<String, Opened> gone = opened.remove(namespace);
        if (gone != null) {
            gone.values().stream().filter(o -> !o.definition().pgvector() || o.location().startsWith("Files"))
                    .forEach(o -> FileEntryStore.forget(fileDirectory(namespace, o.definition())));
        }
    }

    /**
     * Removes what the namespace kept in indexes of a database of their own — the
     * namespace purge clears the application's database by itself — then
     * {@link #forget forgets} it.
     */
    public void purge(Namespace namespace) {
        for (IndexDefinition definition : indexesOf(namespace)) {
            // The application's own database is cleared by the namespace purge.
            if (!definition.pgvector() || databases.inRuntimeDb(definition)) continue;
            DataSource db = databases.database(definition);
            if (db == null) continue;
            try {
                Sql.of(db).update("DELETE FROM " + definition.effectiveTable()
                        + " WHERE namespace = ?", namespace.value());
            } catch (RuntimeException e) {
                log.warn("Index '{}' of namespace '{}' could not be cleared: {}", definition.name(),
                        namespace.value(), e.getMessage());
            }
        }
        forget(namespace);
    }

    @Override
    public VectorStoreRegistry registry() {
        return registryOf(scope.namespace());
    }

    private VectorStoreRegistry registryOf(Namespace namespace) {
        return registries.computeIfAbsent(namespace, openRegistry);
    }

    @Override
    public EmbeddingIndex index() {
        return index(IndexDefinition.DEFAULT);
    }

    @Override
    public EmbeddingIndex index(String name) {
        Namespace namespace = scope.namespace();
        EmbeddingIndex index = open(namespace, name).index();
        importOnce(namespace);
        return index;
    }

    @Override
    public List<IndexDefinition> indexes() {
        return indexesOf(scope.namespace());
    }

    private List<IndexDefinition> indexesOf(Namespace namespace) {
        Map<String, IndexDefinition> all = new LinkedHashMap<>();
        all.put(IndexDefinition.DEFAULT, host.builtIn().get(IndexDefinition.DEFAULT));
        all.put(IndexDefinition.CHAT_UPLOADS, host.builtIn().get(IndexDefinition.CHAT_UPLOADS));
        registryOf(namespace).indexes().forEach(i -> all.put(i.name(), i));
        return List.copyOf(all.values());
    }

    @Override
    public boolean isBuiltIn(String name) {
        return host.builtIn().containsKey(name) && registry().index(name).isEmpty();
    }

    @Override
    public void saveIndex(IndexDefinition index) {
        String password = index.password();
        // Kept encrypted like an LLM config's key; a ${VAR} placeholder stays as it is.
        if (password != null && host.encryption() != null
                && !EnvVarResolver.containsPlaceholder(password)) {
            index = index.withPassword(password.startsWith(EncryptionHelper.ENC)
                    ? host.encryption().reencryptEarlierScheme(password)
                    : host.encryption().encryptTagged(password));
        }
        registry().saveIndex(index);
        Map<String, Opened> byName = opened.get(scope.namespace());
        if (byName != null) byName.remove(index.name());
    }

    @Override
    public void deleteIndex(String name) {
        registry().deleteIndex(name);
        Map<String, Opened> byName = opened.get(scope.namespace());
        if (byName != null) byName.remove(name);
    }

    @Override
    public String indexLocation() {
        return indexLocation(IndexDefinition.DEFAULT);
    }

    @Override
    public String indexLocation(String name) {
        return open(scope.namespace(), name).location();
    }

    @Override
    public String indexOf(VectorStoreInstance instance) {
        if (instance.index() != null && !instance.index().isBlank()) {
            return instance.index();
        }
        // No index of its own: the template's rule, by the template's name.
        return template(instance.templateName()).map(VectorStoreTemplate::effectiveIndex)
                .orElseGet(() -> new VectorStoreTemplate(instance.templateName() == null ? "" : instance.templateName(),
                        null, null, null).effectiveIndex());
    }

    private IndexDefinition definition(Namespace namespace, String name) {
        return registryOf(namespace).index(name)
                .or(() -> Optional.ofNullable(host.builtIn().get(name)))
                .orElseThrow(() -> new IllegalArgumentException("There is no index '" + name + "'"));
    }

    /** The index {@code name} of the namespace, opened again when its definition changed. */
    private Opened open(Namespace namespace, String name) {
        IndexDefinition definition = definition(namespace, name);
        Map<String, Opened> byName = opened.computeIfAbsent(namespace, ns -> new ConcurrentHashMap<>());
        Opened known = byName.get(name);
        if (known != null && known.definition().equals(definition)) {
            return known;
        }
        Opened fresh = openIndex(namespace, definition);
        byName.put(name, fresh);
        return fresh;
    }

    private Opened openIndex(Namespace namespace, IndexDefinition definition) {
        String fileReason = host.fileReason();
        if (definition.pgvector()) {
            DataSource db = databases.database(definition);
            Optional<String> problem = db == null ? Optional.empty() : PostgresVectorStores.pgvectorProblem(db);
            if (db == null) {
                fileReason = "no database for pgvector (file persistence)";
            } else if (problem.isPresent() && definition.url() != null) {
                // A database of its own was asked for: no quiet fallback to files, which
                // would split the index — the definition is unusable until the database is.
                throw new IllegalStateException("Index '" + definition.name() + "': the database "
                        + IndexDatabases.withoutCredentials(definition.url()) + " " + problem.get());
            } else if (problem.isPresent()) {
                fileReason = "the application's Postgres " + problem.get();
            } else {
                Sql sql = definition.url() == null && host.runtimeSql() != null ? host.runtimeSql() : Sql.of(db);
                String where = definition.url() != null ? IndexDatabases.withoutCredentials(definition.url())
                        : systemDatabase().orElse("the application's database");
                return new Opened(definition, new PgEmbeddingIndex(sql, ScopeSupplier.fixed(namespace), definition.effectiveTable(),
                        host.json()),
                        "Postgres (pgvector), " + where + " — table " + definition.effectiveTable());
            }
        }
        Path dir = fileDirectory(namespace, definition);
        return new Opened(definition, FileEntryStore.index(dir, host.json()),
                "Files in " + dir + (fileReason == null ? "" : " — " + fileReason));
    }

    @Override
    public Optional<String> systemDatabase() {
        return databases.systemDatabase();
    }

    private Path fileDirectory(Namespace namespace, IndexDefinition definition) {
        return host.baseDir().resolve(namespace.value()).resolve(definition.effectiveDirectory());
    }

    /** Imports the namespace's old stores into the indexes its stores name, once per process. */
    private void importOnce(Namespace namespace) {
        if (legacy == null || !imported.add(namespace)) {
            return;
        }
        try {
            legacy.importInto(namespace, registryOf(namespace),
                    instance -> open(namespace, indexOf(instance)).index(),
                    defaultTemplate, this::embeddingModel);
        } catch (RuntimeException e) {
            // The new stores work regardless; the next start tries again.
            log.warn("Vector stores of namespace '{}' from before 0.9 could not all be imported: {}",
                    namespace.value(), e.getMessage(), e);
        }
    }

    @Override
    public List<VectorStoreTemplate> templates() {
        List<VectorStoreTemplate> all = new ArrayList<>();
        all.add(defaultTemplate);
        all.addAll(registry().templates());
        return all;
    }

    @Override
    public Optional<VectorStoreTemplate> template(String name) {
        if (name == null || name.isBlank() || DEFAULT_TEMPLATE.equals(name)) {
            return Optional.of(defaultTemplate);
        }
        return registry().template(name);
    }

    @Override
    public VectorStoreInstance settingsFor(String storeName) {
        return registry().instance(storeName).orElseGet(() ->
                VectorStoreInstance.fromTemplate(storeName, defaultTemplate,
                        VectorStoreInstance.Scope.GLOBAL, null));
    }

    @Override
    public VectorStore open(String storeName, String templateName, VectorStoreInstance.Scope scope, String scopeRef) {
        return open(storeName, templateName, scope, scopeRef, null);
    }

    @Override
    public VectorStore open(String storeName, String templateName, VectorStoreInstance.Scope scope, String scopeRef,
                            String owner) {
        VectorStoreRegistry registry = registry();
        VectorStoreInstance instance = registry.instance(storeName).orElse(null);
        if (instance == null) {
            VectorStoreTemplate template = template(templateName).orElseThrow(() ->
                    new IllegalArgumentException("Unknown vector store template '" + templateName + "'"));
            instance = registry.registerInstance(
                    VectorStoreInstance.fromTemplate(storeName, template, scope, scopeRef, owner));
        } else if (claimsChatStore(instance, storeName, scope, scopeRef, owner)) {
            instance = instance.asChatStore(scopeRef, owner);
            registry.saveInstance(instance);
        }
        return handle(instance);
    }

    @Override
    public VectorStore store(String storeName) {
        return handle(settingsFor(storeName));
    }

    private VectorStore handle(VectorStoreInstance instance) {
        return new VectorStore(instance, registry(), index(indexOf(instance)),
                () -> embeddingModel(instance), texts -> embed(instance, texts));
    }

    /**
     * Whether opening a store for its own chat records the chat and its user on
     * an instance that lacks an owner: one registered before owners were
     * recorded, or one registered under the chat's {@code session-} name with
     * another scope (a tool wrote into it before any upload). An instance that
     * has an owner, or that belongs to another session, is left alone.
     */
    private static boolean claimsChatStore(VectorStoreInstance instance, String storeName,
                                           VectorStoreInstance.Scope scope, String scopeRef, String owner) {
        if (owner == null || scopeRef == null || scope != VectorStoreInstance.Scope.SESSION
                || instance.owner() != null) {
            return false;
        }
        return instance.scope() == VectorStoreInstance.Scope.SESSION
                ? scopeRef.equals(instance.scopeRef())
                : storeName.equals(VectorTools.SESSION_STORE_PREFIX + scopeRef);
    }

    @Override
    public String embeddingModel(VectorStoreInstance instance) {
        return embeddingModels.modelOf(instance);
    }

    private List<float[]> embed(VectorStoreInstance instance, List<String> texts) {
        return embeddingModels.embed(instance, texts);
    }

    @Override
    public List<float[]> embedFor(String storeName, List<String> texts) {
        return embed(settingsFor(storeName), texts);
    }
}
