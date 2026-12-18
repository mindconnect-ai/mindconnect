package ai.mindconnect.vectorstore.domain;

import java.util.Map;
import java.util.Optional;

/**
 * The policy for a family of vector stores: which embedding model fills them (fixed here so every
 * store of the template compares like with like) and which workflow ingests documents into them.
 * Concrete stores are {@link VectorStoreDefinition}s — template + name — and may be created on the
 * fly. Where the vectors live is the template's {@link IndexDefinition index}.
 *
 * @param name              unique template name (e.g. {@code knowledge}, {@code chat-uploads})
 * @param embeddingConfig   LlmConfig name for the embedding model
 * @param ingestionWorkflow workflow started by "Ingest file…"; empty for the direct ingestion
 * @param metadata          free key-values (description, tags, chunking hints)
 * @param version           the stored version this template was read with — a save with a version is
 *                          refused once another save came in between; empty saves without that check
 * @param index             the index its stores keep their chunks in; empty for
 *                          {@value IndexDefinition#CHAT_UPLOADS} on the chat-uploads template,
 *                          {@value IndexDefinition#DEFAULT} on every other
 */
public record VectorStoreTemplate(
        String name,
        String embeddingConfig,
        Optional<String> ingestionWorkflow,
        Map<String, String> metadata,
        Optional<Long> version,
        Optional<String> index
) {

    /** The built-in template, from the host's {@code vector-store.*} settings. */
    public static final String DEFAULT = "default";
    /** The template of the chats' upload stores. */
    public static final String CHAT_UPLOADS = "chat-uploads";

    public VectorStoreTemplate {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        ingestionWorkflow = ingestionWorkflow == null ? Optional.empty() : ingestionWorkflow.filter(w -> !w.isBlank());
        version = version == null ? Optional.empty() : version;
        index = index == null ? Optional.empty() : index.filter(i -> !i.isBlank());
    }

    /** A template without workflow, metadata, version or index of its own. */
    public static VectorStoreTemplate of(String name, String embeddingConfig) {
        return new VectorStoreTemplate(name, embeddingConfig, Optional.empty(), Map.of(), Optional.empty(),
                Optional.empty());
    }

    public VectorStoreTemplate withIngestionWorkflow(String ingestionWorkflow) {
        return new VectorStoreTemplate(name, embeddingConfig, Optional.ofNullable(ingestionWorkflow), metadata,
                version, index);
    }

    public VectorStoreTemplate withMetadata(Map<String, String> metadata) {
        return new VectorStoreTemplate(name, embeddingConfig, ingestionWorkflow, metadata, version, index);
    }

    /** This template as read with, or to be saved against, {@code version}. */
    public VectorStoreTemplate withVersion(long version) {
        return new VectorStoreTemplate(name, embeddingConfig, ingestionWorkflow, metadata, Optional.of(version), index);
    }

    /** This template with its stores in {@code index}. */
    public VectorStoreTemplate withIndex(String index) {
        return new VectorStoreTemplate(name, embeddingConfig, ingestionWorkflow, metadata, version,
                Optional.ofNullable(index));
    }

    /** The index its stores use: as named, else by the rule for templates that name none. */
    public String effectiveIndex() {
        return index.orElseGet(() -> indexByName(name));
    }

    /** The index of a template that names none: chat uploads apart, everything else in the default. */
    public static String indexByName(String templateName) {
        return CHAT_UPLOADS.equals(templateName) ? IndexDefinition.CHAT_UPLOADS : IndexDefinition.DEFAULT;
    }
}
