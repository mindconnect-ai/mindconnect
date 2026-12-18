package ai.mindconnect.vectorstore.port.out;

import ai.mindconnect.vectorstore.domain.IndexDefinition;

import java.util.List;
import java.util.Optional;

/** The index definitions the namespace the current call works in saved — the built-in ones are the host's, not here. */
public interface IndexDefinitionRepository {

    List<IndexDefinition> findAll();

    Optional<IndexDefinition> findById(String name);

    /** Saves the definition, replacing one of the same name. */
    void save(IndexDefinition index);

    void deleteById(String name);
}
