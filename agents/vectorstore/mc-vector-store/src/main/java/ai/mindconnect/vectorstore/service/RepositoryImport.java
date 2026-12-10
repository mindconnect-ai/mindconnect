package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Copies the templates, store definitions with their members, and index definitions a namespace kept in
 * a former place — the registry files, before the stores moved into Postgres — into the repositories in
 * use, while the namespace has neither templates nor definitions there. The former place is left as it was.
 */
public final class RepositoryImport {

    private static final Logger log = LoggerFactory.getLogger(RepositoryImport.class);

    private final RepositorySet from;
    private final RepositorySet to;

    public RepositoryImport(RepositorySet from, RepositorySet to) {
        this.from = from;
        this.to = to;
    }

    /**
     * Copies everything of the namespace the current call works in, unless it has records already.
     *
     * @return how many templates, definitions and index definitions were copied
     */
    public int importNamespace() {
        if (!to.templateRepository().findAll().isEmpty() || !to.definitionRepository().findAll().isEmpty()) {
            return 0;
        }
        int copied = 0;
        for (VectorStoreTemplate template : from.templateRepository().findAll()) {
            // Without a version: stored as the first one, whatever the old place counted.
            to.templateRepository().save(template.version().isPresent()
                    ? VectorStoreTemplate.of(template.name(), template.embeddingConfig())
                            .withMetadata(template.metadata())
                            .withIngestionWorkflow(template.ingestionWorkflow().orElse(null))
                            .withIndex(template.index().orElse(null))
                    : template);
            copied++;
        }
        for (VectorStoreDefinition definition : from.definitionRepository().findAll()) {
            to.definitionRepository().saveIfAbsent(definition);
            from.memberRepository().findAll(definition.name()).forEach(ref -> to.memberRepository().save(definition.name(), ref));
            copied++;
        }
        for (IndexDefinition index : from.indexRepository().findAll()) {
            to.indexRepository().save(index);
            copied++;
        }
        if (copied > 0) {
            log.info("Imported {} vector-store template(s), store(s) and index(es) into the vector stores' persistence",
                    copied);
        }
        return copied;
    }
}
