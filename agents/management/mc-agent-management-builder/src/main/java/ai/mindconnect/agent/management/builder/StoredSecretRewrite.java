package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;

/**
 * Stores the secrets a namespace keeps as ciphertext it hands through — an
 * LLM config's API key, an index's database password — in the current
 * encryption scheme where an earlier one wrote them. Once at start, in every
 * namespace, right after the migrations: both are rewritten when their record
 * is saved, but a config nobody edits would keep its earlier ciphertext for good.
 */
class StoredSecretRewrite {

    private static final Logger log = LoggerFactory.getLogger(StoredSecretRewrite.class);

    private final SecretCipher encryption;
    private final LlmConfigRepository llmConfigRepository;
    private final VectorStoreService vectorStoreService;
    private final ScopeSupplier scope;

    /**
     * The rewrite as the runtime prepares, after the migrations. Only where the runtime keeps credentials
     * encrypted — without a key nothing is — and in the start-up namespace alone where the scope has a home.
     */
    static Plugin plugin(ThreadBoundScopeSupplier scope, Namespace startup) {
        return Plugin.of("stored-secret-rewrite", registry -> registry.before(RegistryHook.START, RegistryHook.preparing(
                () -> registry.find(SecretCipher.class).ifPresent(key -> new StoredSecretRewrite(key,
                        registry.get(LlmConfigRepository.class), registry.find(VectorStoreService.class).orElse(null), scope)
                        .rewriteIn(scope.home().isPresent() ? List.of(startup) : registry.get(NamespaceService.class)
                                .getNamespaces().stream().map(NamespaceDefinition::id).toList()))),
                Ordered.LAST + 1));
    }

    /** @param vectorStoreService {@code null} where the runtime keeps no indexes */
    StoredSecretRewrite(SecretCipher encryption, LlmConfigRepository llmConfigRepository,
                        VectorStoreService vectorStoreService, ScopeSupplier scope) {
        this.encryption = encryption;
        this.llmConfigRepository = llmConfigRepository;
        this.vectorStoreService = vectorStoreService;
        this.scope = scope;
    }

    /** Rewrites in each of {@code namespaces}; a runtime fixed to one namespace works in that one. */
    void rewriteIn(Collection<Namespace> namespaces) {
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            namespaces.forEach(namespace -> bound.runIn(Scope.system(namespace), () -> rewriteBound(namespace)));
        } else {
            rewriteBound(scope.namespace());
        }
    }

    private void rewriteBound(Namespace namespace) {
        try {
            int rewritten = rewriteLlmConfigs() + rewriteIndexes();
            if (rewritten > 0) {
                log.info("{} stored secret(s) in namespace '{}' rewritten from the earlier encryption scheme to AES-GCM",
                        rewritten, namespace.value());
            }
        } catch (RuntimeException e) {
            // A namespace whose store cannot be read must not keep the server from starting:
            // its earlier values are still read, and rewritten when they are saved.
            log.warn("Could not rewrite the stored secrets of namespace '{}' in the current encryption scheme",
                    namespace.value(), e);
        }
    }

    private int rewriteLlmConfigs() {
        int rewritten = 0;
        for (LlmConfig config : llmConfigRepository.findAll()) {
            String apiKey = encryption.reencryptEarlierScheme(config.apiKey());
            if (apiKey != null && !apiKey.equals(config.apiKey())) {
                llmConfigRepository.save(config.withApiKey(apiKey));
                rewritten++;
            }
        }
        return rewritten;
    }

    private int rewriteIndexes() {
        if (vectorStoreService == null) {
            return 0;
        }
        int rewritten = 0;
        // A built-in index is the host's, from its settings: only the namespace's own definitions are stored.
        for (IndexView view : vectorStoreService.findIndexes()) {
            IndexDefinition index = view.definition();
            String stored = index.password().orElse(null);
            String password = view.builtIn() ? null : encryption.reencryptEarlierScheme(stored);
            if (password != null && !password.equals(stored)) {
                vectorStoreService.saveIndex(index.withPassword(password));
                rewritten++;
            }
        }
        return rewritten;
    }
}
