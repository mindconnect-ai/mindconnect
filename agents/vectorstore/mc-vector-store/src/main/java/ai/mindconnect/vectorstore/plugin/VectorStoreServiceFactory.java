package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.vectorstore.service.DefaultVectorStoreService;
import ai.mindconnect.vectorstore.service.DirectIngestion;
import ai.mindconnect.vectorstore.service.EmbeddingModelResolver;
import ai.mindconnect.vectorstore.service.LegacyImport;
import ai.mindconnect.vectorstore.service.LegacyStoreSource;
import ai.mindconnect.vectorstore.service.NamespaceIndexes;
import ai.mindconnect.vectorstore.service.NamespacePreparation;
import ai.mindconnect.vectorstore.service.RepositoryImport;
import ai.mindconnect.vectorstore.service.RepositorySet;
import ai.mindconnect.vectorstore.service.TemplateCatalog;
import ai.mindconnect.vectorstore.service.VectorStoreFactory;

import java.util.List;

/**
 * Puts the {@link VectorStoreService} together from what the registry holds once every plugin is
 * installed: the persistence, the index providers, the sources of former stores, the embedding services —
 * checked by the installation's access guard, the user of a chat known from its session.
 */
final class VectorStoreServiceFactory {

    private final PluginRegistry registry;

    VectorStoreServiceFactory(PluginRegistry registry) {
        this.registry = registry;
    }

    VectorStoreService create(BuiltInIndexSet builtIn, String embeddingConfig) {
        ScopeSupplier scope = registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
        RepositorySet repositories = registry.get(VectorStorePersistence.class).repositories();
        NamespaceIndexes namespaceIndexes = new NamespaceIndexes(builtIn.definitions(),
                repositories.indexRepository(),
                new ProvidedIndexBackend(registry.all(EmbeddingIndexProvider.class), builtIn.fileReason()),
                registry.find(SecretCipher.class), scope);
        TemplateCatalog templateCatalog = TemplateCatalog.of(embeddingConfig, repositories.templateRepository());
        VectorStoreFactory vectorStoreFactory = new VectorStoreFactory(templateCatalog, namespaceIndexes,
                repositories.memberRepository(),
                new EmbeddingModelResolver(registry.supplier(LlmEmbeddingGateway.class),
                        registry.supplier(LlmConfigRepository.class),
                        // The runtime's chain; a library without one reads the process environment it runs in.
                        () -> registry.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system)),
                DirectIngestion.countingWith(registry.find(TokenCounter.class)));
        List<RepositoryImport> imports = registry.all(VectorStoreImportSource.class).stream()
                .map(source -> new RepositoryImport(source.persistence().get().repositories(), repositories))
                .toList();
        LegacyImport legacy = new LegacyImport(registry.all(LegacyStoreSource.class), repositories, templateCatalog);
        DefaultVectorStoreService unchecked = new DefaultVectorStoreService(templateCatalog, repositories,
                namespaceIndexes, vectorStoreFactory, new NamespacePreparation(scope, imports, legacy, vectorStoreFactory));
        return AccessChecking.of(unchecked, registry);
    }
}
