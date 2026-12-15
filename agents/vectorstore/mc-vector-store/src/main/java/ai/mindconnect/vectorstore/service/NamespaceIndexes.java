package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The indexes of the namespace the current call works in: the host's built-in definitions, as the
 * namespace may have redefined them, and its own; each opened on first use and kept, and opened again
 * when its definition changed — a namespace may define its indexes its own way.
 */
public final class NamespaceIndexes {

    private static final Logger log = LoggerFactory.getLogger(NamespaceIndexes.class);

    private final Map<String, IndexDefinition> builtIn;
    private final IndexDefinitionRepository indexDefinitionRepository;
    private final IndexBackend backend;
    private final Optional<SecretCipher> encryption;
    private final ScopeSupplier scope;
    /** The indexes opened per namespace, by name, with the definition they were opened from. */
    private final Map<Namespace, Map<String, Opened>> opened = new ConcurrentHashMap<>();

    private record Opened(IndexDefinition definition, IndexOpening opening) {}

    /**
     * @param builtIn    the host's definitions, {@value IndexDefinition#DEFAULT} and
     *                   {@value IndexDefinition#CHAT_UPLOADS}, in the order they are listed
     * @param encryption encrypts the passwords of saved definitions; empty stores them as given
     */
    public NamespaceIndexes(List<IndexDefinition> builtIn, IndexDefinitionRepository indexDefinitionRepository,
                            IndexBackend backend, Optional<SecretCipher> encryption, ScopeSupplier scope) {
        Map<String, IndexDefinition> byName = new LinkedHashMap<>();
        builtIn.forEach(definition -> byName.put(definition.name(), definition));
        this.builtIn = byName;
        this.indexDefinitionRepository = indexDefinitionRepository;
        this.backend = backend;
        this.encryption = encryption;
        this.scope = scope;
    }

    /** The built-in definitions first, as the namespace may have redefined them, then its own. */
    public List<IndexView> findAll() {
        return definitions().values().stream().map(this::view).toList();
    }

    public Optional<IndexView> find(String name) {
        return Optional.ofNullable(definitions().get(name)).map(this::view);
    }

    /** @throws IllegalArgumentException when there is no index {@code name} */
    public IndexDefinition definition(String name) {
        return indexDefinitionRepository.findById(name)
                .or(() -> Optional.ofNullable(builtIn.get(name)))
                .orElseThrow(() -> new IllegalArgumentException("There is no index '" + name + "'"));
    }

    /**
     * The index {@code name}, opened again when its definition changed.
     *
     * @throws IllegalArgumentException when there is no such index
     * @throws IllegalStateException    when its database of its own cannot be used
     */
    public EmbeddingIndex index(String name) {
        return open(name).index().orElseThrow();
    }

    /** Where the index {@code name} lives, for people. */
    public String location(String name) {
        return open(name).text();
    }

    /** Saves a definition of the namespace, its password encrypted; a built-in name moves that index. */
    public IndexView save(IndexDefinition index) {
        IndexDefinition stored = index.password().map(password -> index.withPassword(encrypted(password))).orElse(index);
        indexDefinitionRepository.save(stored);
        forget(scope.namespace(), stored.name());
        return view(stored);
    }

    /** Deletes the namespace's definition; a built-in name then falls back to the host's. */
    public boolean delete(String name) {
        boolean existed = indexDefinitionRepository.findById(name).isPresent();
        indexDefinitionRepository.deleteById(name);
        forget(scope.namespace(), name);
        return existed;
    }

    public Optional<String> systemDatabase() {
        return backend.systemDatabase();
    }

    /**
     * Removes what {@code namespace} kept in its indexes where nothing else does — the namespace purge
     * clears the application's database and the namespace's folder by itself — and forgets them.
     */
    public void purge(Namespace namespace) {
        scope.runIn(Scope.system(namespace), () -> definitions().values().forEach(definition -> {
            try {
                backend.purge(namespace, definition);
            } catch (RuntimeException e) {
                log.warn("Index '{}' of namespace '{}' could not be cleared: {}", definition.name(),
                        namespace.value(), e.getMessage());
            }
            backend.forget(namespace, definition);
        }));
        opened.remove(namespace);
    }

    private Map<String, IndexDefinition> definitions() {
        Map<String, IndexDefinition> all = new LinkedHashMap<>(builtIn);
        indexDefinitionRepository.findAll().forEach(index -> all.put(index.name(), index));
        return all;
    }

    private IndexView view(IndexDefinition definition) {
        String location;
        try {
            location = location(definition.name());
        } catch (IllegalStateException unusable) {
            location = unusable.getMessage();
        }
        boolean redefined = indexDefinitionRepository.findById(definition.name()).isPresent();
        return new IndexView(definition, builtIn.containsKey(definition.name()) && !redefined, location);
    }

    private IndexOpening open(String name) {
        Namespace namespace = scope.namespace();
        IndexDefinition definition = definition(name);
        Map<String, Opened> byName = opened.computeIfAbsent(namespace, ns -> new ConcurrentHashMap<>());
        Opened known = byName.get(name);
        if (known != null && known.definition().equals(definition)) {
            return known.opening();
        }
        IndexOpening fresh = backend.open(namespace, definition);
        byName.put(name, new Opened(definition, fresh));
        return fresh;
    }

    private void forget(Namespace namespace, String name) {
        Map<String, Opened> byName = opened.get(namespace);
        if (byName != null) {
            byName.remove(name);
        }
    }

    /** Kept encrypted like an LLM config's key; a {@code ${VAR}} placeholder stays as it is. */
    private String encrypted(String password) {
        if (encryption.isEmpty() || EnvVarResolver.containsPlaceholder(password)) {
            return password;
        }
        SecretCipher cipher = encryption.get();
        return password.startsWith(SecretCipher.ENC) ? cipher.reencryptEarlierScheme(password)
                : cipher.encryptTagged(password);
    }
}
