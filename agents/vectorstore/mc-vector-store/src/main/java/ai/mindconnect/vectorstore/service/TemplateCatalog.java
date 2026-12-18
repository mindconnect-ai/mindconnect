package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The templates of the namespace the current call works in: the built-in {@value VectorStoreTemplate#DEFAULT}
 * from the host's settings — not persisted, always present — and the persisted ones.
 */
public final class TemplateCatalog {

    /** The workflow both built-in templates name for "Ingest file…". */
    public static final String FILE_INGESTION = "file-ingestion";

    private final VectorStoreTemplate defaultTemplate;
    private final VectorStoreTemplateRepository vectorStoreTemplateRepository;

    private TemplateCatalog(VectorStoreTemplate defaultTemplate,
                            VectorStoreTemplateRepository vectorStoreTemplateRepository) {
        this.defaultTemplate = defaultTemplate;
        this.vectorStoreTemplateRepository = vectorStoreTemplateRepository;
    }

    /** The persisted templates beside the built-in default, which embeds with {@code embeddingConfig}. */
    public static TemplateCatalog of(String embeddingConfig, VectorStoreTemplateRepository repository) {
        return new TemplateCatalog(VectorStoreTemplate.of(VectorStoreTemplate.DEFAULT, embeddingConfig)
                .withIngestionWorkflow(FILE_INGESTION)
                .withMetadata(Map.of("description", "Built-in template from the vector-store.* settings")),
                repository);
    }

    public VectorStoreTemplate defaultTemplate() {
        return defaultTemplate;
    }

    public List<VectorStoreTemplate> findAll() {
        List<VectorStoreTemplate> all = new ArrayList<>();
        all.add(defaultTemplate);
        all.addAll(vectorStoreTemplateRepository.findAll());
        return all;
    }

    /** The template {@code name}; an empty or the default name is the built-in default. */
    public Optional<VectorStoreTemplate> find(String name) {
        if (name == null || name.isBlank() || VectorStoreTemplate.DEFAULT.equals(name)) {
            return Optional.of(defaultTemplate);
        }
        return vectorStoreTemplateRepository.findById(name);
    }

    /**
     * The template of the chats' upload stores, saved first when the namespace has none: the same
     * embedding config as the default, the file ingestion workflow.
     */
    public VectorStoreTemplate chatUploads() {
        return vectorStoreTemplateRepository.findById(VectorStoreTemplate.CHAT_UPLOADS).orElseGet(() ->
                vectorStoreTemplateRepository.save(
                        VectorStoreTemplate.of(VectorStoreTemplate.CHAT_UPLOADS, defaultTemplate.embeddingConfig())
                                .withIngestionWorkflow(FILE_INGESTION)
                                .withMetadata(Map.of("description", "Per-chat-session upload stores (auto-created)"))));
    }

    public VectorStoreTemplate save(VectorStoreTemplate template) {
        return vectorStoreTemplateRepository.save(template);
    }

    public void delete(String name) {
        vectorStoreTemplateRepository.deleteById(name);
    }
}
