package ai.mindconnect.vectorstore.port.out;

import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

import java.util.List;
import java.util.Optional;

/** The store definitions of the namespace the current call works in, found by the {@link VectorStoreDefinition#keyOf key} of their name. */
public interface VectorStoreDefinitionRepository {

    List<VectorStoreDefinition> findAll();

    Optional<VectorStoreDefinition> findById(String name);

    /** Overwrites the definition. */
    void save(VectorStoreDefinition definition);

    /**
     * Saves the definition unless one of its name exists; the existing one wins. Looking and writing are
     * one step, so of two concurrent calls for one name exactly one is written and both get it back.
     */
    VectorStoreDefinition saveIfAbsent(VectorStoreDefinition definition);

    void deleteById(String name);
}
