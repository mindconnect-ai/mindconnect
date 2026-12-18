package ai.mindconnect.vectorstore.port.out;

import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.Optional;

/** The templates of the namespace the current call works in, found by the {@link ai.mindconnect.vectorstore.domain.VectorStoreDefinition#keyOf key} of their name. */
public interface VectorStoreTemplateRepository {

    List<VectorStoreTemplate> findAll();

    Optional<VectorStoreTemplate> findById(String name);

    /**
     * Saves the template: the version it carries is checked against the stored one and it is stored one
     * higher, as one step (no version: no check).
     *
     * @return the template as stored, with its new version
     * @throws ai.mindconnect.common.StaleVersionException when it was saved by someone else meanwhile
     */
    VectorStoreTemplate save(VectorStoreTemplate template);

    void deleteById(String name);
}
