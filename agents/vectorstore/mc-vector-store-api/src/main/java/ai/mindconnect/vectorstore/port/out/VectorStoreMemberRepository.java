package ai.mindconnect.vectorstore.port.out;

import ai.mindconnect.vectorstore.domain.EntityRef;

import java.util.List;

/** Which entities each store of the namespace the current call works in lists, stores named by name or key. */
public interface VectorStoreMemberRepository {

    /** The members of the store, in the order they were added. Empty for an unknown store. */
    List<EntityRef> findAll(String store);

    /** The keys of the stores that list {@code member} — whether anything still needs its chunks. */
    List<String> findStores(EntityRef member);

    /** Lists {@code member} in the store; listing it again changes nothing. */
    void save(String store, EntityRef member);

    /** Takes {@code member} off the store; not listed is fine. */
    void delete(String store, EntityRef member);

    /** Takes every member off the store. */
    void deleteAll(String store);
}
