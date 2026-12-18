package ai.mindconnect.agent.tools.document;


/**
 * Module-local singleton {@link DocumentReader}, shared by the document-reading
 * tool factories so they hit the same parsed-document cache.
 */
final class SharedDocumentReader {
    private SharedDocumentReader() {}
    static final DocumentReader INSTANCE = new DocumentReader();
}
