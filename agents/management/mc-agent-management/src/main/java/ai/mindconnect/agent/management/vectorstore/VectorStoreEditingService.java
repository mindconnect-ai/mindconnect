package ai.mindconnect.agent.management.vectorstore;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Keeping indexes and filling stores the way a person does it, whatever the client, over the runtime's
 * {@link VectorStoreService} and file store, which ask the access policy: an index is shown without its password
 * and saved keeping the stored one where none is given; a file enters a store, made on first use, through the
 * ingestion workflow its template names, else read and chunked directly. A store the caller may not read does not
 * exist ({@link NoSuchElementException}); what it may read but not change is refused as the store service refuses
 * it. Without vector stores in the runtime every method throws {@link IllegalStateException}.
 */
public interface VectorStoreEditingService {

    /** What a password is shown as. */
    String MASKED_PASSWORD = "***";

    /** The namespace's indexes, each password shown as {@value #MASKED_PASSWORD}. */
    List<IndexView> findIndexes();

    Optional<IndexView> findIndex(String name);

    /**
     * A missing or masked password keeps the one stored under that name; an index without a URL keeps none.
     *
     * @return the index as saved, its password masked
     */
    IndexView saveIndex(IndexDefinition index);

    /**
     * A stored file the caller may read, into the store: indexed once under its id, only listed where it is
     * indexed already. Anyone else's file is unknown, as ingesting it would put its content where the caller can
     * search it.
     *
     * @return a summary for people
     * @throws IllegalArgumentException for no such file, or one the caller may not read
     */
    String ingest(String storeName, String fileId) throws IOException;

    /**
     * An upload, kept in the file store as the caller's file first and then ingested as that stored file.
     *
     * @param contentType the upload's media type; {@code null} where it has none
     * @return a summary for people
     */
    String ingest(String storeName, String fileName, String contentType, InputStream content) throws IOException;

    /**
     * Takes every member with the id off the store: a document of the store leaves the index with it, a stored
     * file stays for the other stores that list it.
     *
     * @return how many members had the id
     */
    int removeMember(String storeName, String entityId);
}
