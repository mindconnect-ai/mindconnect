package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

/**
 * The one {@link VectorStoreService}: templates from the host's settings plus the persisted ones, store
 * definitions and their members, and the indexes of the namespace the current call works in. Every call
 * first prepares its namespace once ({@link NamespacePreparation}).
 */
public final class DefaultVectorStoreService implements VectorStoreService {

    private static final Logger log = LoggerFactory.getLogger(DefaultVectorStoreService.class);

    private final TemplateCatalog templateCatalog;
    private final VectorStoreDefinitionRepository vectorStoreDefinitionRepository;
    private final VectorStoreMemberRepository vectorStoreMemberRepository;
    private final NamespaceIndexes namespaceIndexes;
    private final VectorStoreFactory vectorStoreFactory;
    private final NamespacePreparation namespacePreparation;

    public DefaultVectorStoreService(TemplateCatalog templateCatalog,
                                     VectorStoreDefinitionRepository vectorStoreDefinitionRepository,
                                     VectorStoreMemberRepository vectorStoreMemberRepository,
                                     NamespaceIndexes namespaceIndexes, VectorStoreFactory vectorStoreFactory,
                                     NamespacePreparation namespacePreparation) {
        this.templateCatalog = templateCatalog;
        this.vectorStoreDefinitionRepository = vectorStoreDefinitionRepository;
        this.vectorStoreMemberRepository = vectorStoreMemberRepository;
        this.namespaceIndexes = namespaceIndexes;
        this.vectorStoreFactory = vectorStoreFactory;
        this.namespacePreparation = namespacePreparation;
    }

    @Override
    public VectorStore get(String name) {
        namespacePreparation.ensure();
        return vectorStoreFactory.create(vectorStoreDefinitionRepository.findById(name).orElseGet(() ->
                VectorStoreDefinition.fromTemplate(name, templateCatalog.defaultTemplate(), StoreScope.GLOBAL,
                        Optional.empty())));
    }

    @Override
    public VectorStore getOrCreate(String name, VectorStoreSpec spec) {
        namespacePreparation.ensure();
        StoreScope scope = ChatStorePolicy.scopeFor(name, spec);
        Optional<UserId> owner = ChatStorePolicy.ownerFor(scope, spec.caller());
        VectorStoreDefinition definition = vectorStoreDefinitionRepository.findById(name).orElse(null);
        if (definition == null) {
            String templateName = spec.template().orElse(VectorStoreTemplate.DEFAULT);
            VectorStoreTemplate template = templateCatalog.find(templateName).orElseThrow(() ->
                    new IllegalArgumentException("Unknown vector store template '" + templateName + "'"));
            definition = register(VectorStoreDefinition.fromTemplate(name, template, scope, owner));
        } else {
            Optional<VectorStoreDefinition> claimed = ChatStorePolicy.claim(definition, scope, owner);
            if (claimed.isPresent()) {
                definition = claimed.get();
                vectorStoreDefinitionRepository.save(definition);
            }
        }
        return vectorStoreFactory.create(definition);
    }

    @Override
    public VectorStore getOrCreateChatStore(SessionId chat, Optional<UserId> user) {
        namespacePreparation.ensure();
        VectorStoreTemplate template = templateCatalog.chatUploads();
        return getOrCreate(chatStoreName(chat), VectorStoreSpec.of()
                .withTemplate(template.name())
                .withScope(StoreScope.session(chat))
                .withCaller(VectorStoreCaller.of(user, List.of(chat))));
    }

    @Override
    public String chatStoreName(SessionId chat) {
        return ChatStorePolicy.chatStoreName(chat);
    }

    @Override
    public Optional<SessionId> chatOf(String name) {
        namespacePreparation.ensure();
        return ChatStorePolicy.chatOf(name, vectorStoreDefinitionRepository.findById(name));
    }

    @Override
    public boolean isReachable(String name, VectorStoreCaller caller) {
        namespacePreparation.ensure();
        return ChatStorePolicy.isReachable(name, vectorStoreDefinitionRepository.findById(name), caller);
    }

    @Override
    public AccessResource.VectorStore resourceOf(String name) {
        namespacePreparation.ensure();
        return ChatStorePolicy.resource(name, vectorStoreDefinitionRepository.findById(name));
    }

    @Override
    public List<VectorStoreDefinition> findDefinitions() {
        namespacePreparation.ensure();
        return vectorStoreDefinitionRepository.findAll();
    }

    @Override
    public Optional<VectorStoreDefinition> findDefinition(String name) {
        namespacePreparation.ensure();
        return vectorStoreDefinitionRepository.findById(name);
    }

    @Override
    public void saveDefinition(VectorStoreDefinition definition) {
        namespacePreparation.ensure();
        vectorStoreDefinitionRepository.save(definition);
    }

    @Override
    public void deleteDefinition(String name) {
        namespacePreparation.ensure();
        VectorStore store = get(name);
        store.members().forEach(store::removeMember);
        vectorStoreMemberRepository.deleteAll(name);
        vectorStoreDefinitionRepository.deleteById(name);
    }

    @Override
    public List<String> findStoresListing(EntityRef member) {
        namespacePreparation.ensure();
        return vectorStoreMemberRepository.findStores(member);
    }

    @Override
    public List<VectorStoreTemplate> findTemplates() {
        namespacePreparation.ensure();
        return templateCatalog.findAll();
    }

    @Override
    public Optional<VectorStoreTemplate> findTemplate(String name) {
        namespacePreparation.ensure();
        return templateCatalog.find(name);
    }

    @Override
    public VectorStoreTemplate saveTemplate(VectorStoreTemplate template) {
        namespacePreparation.ensure();
        return templateCatalog.save(template);
    }

    @Override
    public void deleteTemplate(String name) {
        namespacePreparation.ensure();
        templateCatalog.delete(name);
    }

    @Override
    public List<IndexView> findIndexes() {
        namespacePreparation.ensure();
        return namespaceIndexes.findAll();
    }

    @Override
    public Optional<IndexView> findIndex(String name) {
        namespacePreparation.ensure();
        return namespaceIndexes.find(name);
    }

    @Override
    public IndexView saveIndex(IndexDefinition index) {
        namespacePreparation.ensure();
        return namespaceIndexes.save(index);
    }

    @Override
    public boolean deleteIndex(String name) {
        namespacePreparation.ensure();
        return namespaceIndexes.delete(name);
    }

    @Override
    public Optional<String> systemDatabase() {
        return namespaceIndexes.systemDatabase();
    }

    @Override
    public void purge(Namespace namespace) {
        namespaceIndexes.purge(namespace);
        namespacePreparation.forget(namespace);
    }

    /** Registers the definition unless one of its name exists; the existing one wins. */
    private VectorStoreDefinition register(VectorStoreDefinition candidate) {
        VectorStoreDefinition stored = vectorStoreDefinitionRepository.saveIfAbsent(candidate);
        if (stored == candidate) {
            log.info("Registered vector store '{}' from template '{}' (scope {})", candidate.name(),
                    candidate.templateName().orElse(""), candidate.scope());
        }
        return stored;
    }
}
